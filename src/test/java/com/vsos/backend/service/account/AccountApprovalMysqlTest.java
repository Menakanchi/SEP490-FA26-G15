package com.vsos.backend.service.account;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.repository.accountrequest.AccountRequestRepository;
import com.vsos.backend.repository.common.AdminRepository;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser;
import com.vsos.backend.service.accountrequest.AccountRequestService;
import com.vsos.backend.service.accountrequest.CompanyEmailGenerator;
import com.vsos.backend.service.notification.NotificationService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Opt-in only: explicitly provision a completely empty local test database. Never drops tables/data. */
@EnabledIfEnvironmentVariable(named = "VSOS_ACCOUNT_APPROVAL_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_account_approval_test[?].*")
class AccountApprovalMysqlTest {
    @Test void simultaneousApprovalAndRollbackAreAtomic() throws Exception {
        String password = System.getenv("VSOS_ACCOUNT_APPROVAL_PASSWORD");
        assertThat(password).as("an explicit password for the isolated database is required").isNotNull();
        var ds = new DriverManagerDataSource(System.getenv("VSOS_ACCOUNT_APPROVAL_URL"), "root", password);
        var jdbc = new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class))
                .as("database must be empty; test never removes existing data").isZero();
        jdbc.execute("CREATE TABLE roles (id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY, code VARCHAR(30) NOT NULL UNIQUE) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE users (id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY, email VARCHAR(255) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL, role_id BIGINT UNSIGNED NOT NULL, is_active BOOLEAN NOT NULL DEFAULT TRUE, auth_version BIGINT NOT NULL DEFAULT 0, last_name VARCHAR(80) NOT NULL, middle_name VARCHAR(80), first_name VARCHAR(80) NOT NULL) ENGINE=InnoDB");
        jdbc.update("INSERT INTO roles(code) VALUES ('EXPERIENCER'),('ADMIN'),('MANAGER'),('ENGINEER'),('REVIEWER')");
        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT 'manager@example.test','hash',id,'M','M' FROM roles WHERE code='MANAGER'");
        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT 'admin@example.test','hash',id,'A','A' FROM roles WHERE code='ADMIN'");
        new ResourceDatabasePopulator(new FileSystemResource("database/mysql/migrations/033_2026-12-01_account_requests.sql")).execute(ds);
        jdbc.execute("CREATE TABLE workspace_members (id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT, user_id BIGINT UNSIGNED NOT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE project_members (id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT, user_id BIGINT UNSIGNED NOT NULL) ENGINE=InnoDB");
        var notifications = mock(NotificationService.class);
        var db = new Db(jdbc);
        var service = new AccountRequestService(new AccountRequestRepository(db), new AccountRequestExcelParser(), notifications,
                new AdminRepository(db), new LegacyAwarePasswordEncoder(), new CompanyEmailGenerator(), mock(ApplicationEventPublisher.class));
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        byte[] firstFile = workbook("one@example.test", "ENGINEER");
        long first = tx.execute(status -> service.create(1, "First", "description", "accounts.xlsx", firstFile));
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var tasks = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                start.await();
                try {
                    tx.executeWithoutResult(status -> service.approve(2, first));
                    return "APPROVED";
                } catch (InvalidRequestException expected) { return "ALREADY_PROCESSED"; }
            })).toList();
            start.countDown();
            assertThat(List.of(tasks.get(0).get(30, TimeUnit.SECONDS), tasks.get(1).get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("APPROVED", "ALREADY_PROCESSED");
        }
        assertThat(jdbc.queryForObject("SELECT status FROM account_requests WHERE id=?", String.class, first)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE personal_email='one@example.test'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_request_items WHERE request_id=? AND created_user_id IS NOT NULL AND pending_personal_email IS NULL", Integer.class, first)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM project_members", Integer.class)).isZero();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> service.approve(2, first))).isInstanceOf(InvalidRequestException.class);

        long second = tx.execute(status -> service.create(1, "Second", "description", "accounts.xlsx", workbook("two@example.test", "REVIEWER")));
        doThrow(new IllegalStateException("notification unavailable")).when(notifications).notify(eq(1L), eq(2L), isNull(),
                eq("SYSTEM"), eq("Yêu cầu cấp tài khoản đã được duyệt"), anyString(), eq("ACCOUNT_REQUEST"), eq(second));
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> service.approve(2, second))).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM account_requests WHERE id=?", String.class, second)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE personal_email='two@example.test'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_request_items WHERE request_id=? AND created_user_id IS NULL AND pending_personal_email='two@example.test'", Integer.class, second)).isEqualTo(1);
    }

    private static byte[] workbook(String email, String role) {
        try (var book = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Members");
            var header = sheet.createRow(0);
            String[] names = {"last_name","middle_name","first_name","personal_email","role"};
            for (int i=0; i<names.length; i++) header.createCell(i).setCellValue(names[i]);
            var row = sheet.createRow(1);
            String[] values = {"Nguyễn","Văn","An",email,role};
            for (int i=0; i<values.length; i++) row.createCell(i).setCellValue(values[i]);
            book.write(output);
            return output.toByteArray();
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
}
