package com.vsos.backend.service.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import com.vsos.backend.repository.accountrequest.AccountRequestRepository;
import com.vsos.backend.repository.common.Db;
import java.util.List;

/** Runs only against an explicitly provisioned empty, disposable localhost database. */
@EnabledIfEnvironmentVariable(named = "VSOS_ACCOUNT_MIGRATION_URL",
        matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_account_request_migration_test[?].*")
class AccountRequestMigrationMysqlTest {
    @Test
    void preservesExistingUsersAndReservesOnlyPendingEmails() {
        String password = System.getenv("VSOS_ACCOUNT_MIGRATION_PASSWORD");
        assertThat(password).as("disposable MySQL password must be explicitly provided").isNotNull();
        var ds = new DriverManagerDataSource(System.getenv("VSOS_ACCOUNT_MIGRATION_URL"), "root", password);
        var jdbc = new JdbcTemplate(ds);
        Integer existingTables = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class);
        assertThat(existingTables).as("test database must be empty; no existing data is removed").isZero();

        jdbc.execute("CREATE TABLE users (id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY, email VARCHAR(255) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL, last_name VARCHAR(80) NOT NULL, first_name VARCHAR(80) NOT NULL) ENGINE=InnoDB");
        jdbc.update("INSERT INTO users(email,password_hash,last_name,first_name) VALUES (?,?,?,?)", "old@example.test", "existing-hash", "Họ", "Tên");
        new ResourceDatabasePopulator(new FileSystemResource("database/mysql/migrations/033_2026-12-01_account_requests.sql")).execute(ds);
        assertThat(jdbc.queryForMap("SELECT email,password_hash,personal_email,must_change_password FROM users WHERE id=1"))
                .containsEntry("email", "old@example.test").containsEntry("password_hash", "existing-hash")
                .containsEntry("personal_email", null).containsEntry("must_change_password", false);

        jdbc.update("INSERT INTO account_requests(title,description,requested_by_user_id,file_name,file_content) VALUES (?,?,?,?,?)", "First", "Test", 1, "test.xlsx", new byte[]{1});
        jdbc.update("INSERT INTO account_requests(title,description,requested_by_user_id,file_name,file_content) VALUES (?,?,?,?,?)", "Second", "Test", 1, "test.xlsx", new byte[]{2});
        String insert = "INSERT INTO account_request_items(request_id,`row_number`,last_name,first_name,personal_email,pending_personal_email,requested_role) VALUES (?,?,?,?,?,?,?)";
        jdbc.update(insert, 1, 2, "Họ", "Tên", "candidate@example.test", "candidate@example.test", "ENGINEER");
        assertThatThrownBy(() -> jdbc.update(insert, 2, 2, "Họ", "Tên", "candidate@example.test", "candidate@example.test", "REVIEWER"))
                .isInstanceOf(DuplicateKeyException.class);

        // Upgrade a populated 033 database: delivery metadata must preserve existing pending items.
        new ResourceDatabasePopulator(new FileSystemResource("database/mysql/migrations/034_2026-12-01_account_request_delivery.sql")).execute(ds);
        var upgraded = jdbc.queryForMap("SELECT personal_email,pending_personal_email,email_status,email_lease_token,email_lease_until,email_attempts FROM account_request_items WHERE request_id=1");
        assertThat(upgraded).containsEntry("personal_email", "candidate@example.test")
                .containsEntry("pending_personal_email", "candidate@example.test")
                .containsEntry("email_status", "PENDING").containsEntry("email_lease_token", null)
                .containsEntry("email_lease_until", null);
        assertThat(((Number) upgraded.get("email_attempts")).longValue()).isZero();
        assertThat(jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='account_request_items' AND index_name='idx_account_item_delivery' ORDER BY SEQ_IN_INDEX", String.class))
                .containsExactly("email_status", "email_lease_until", "id");
        assertThat(jdbc.queryForMap("SELECT email,password_hash,personal_email,must_change_password FROM users WHERE id=1"))
                .containsEntry("email", "old@example.test").containsEntry("password_hash", "existing-hash")
                .containsEntry("personal_email", null).containsEntry("must_change_password", false);

        new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(status -> {
            jdbc.update("UPDATE account_requests SET status='REJECTED' WHERE id=1");
            jdbc.update("UPDATE account_request_items SET pending_personal_email=NULL WHERE request_id=1");
        });
        assertThat(jdbc.update(insert, 2, 2, "Họ", "Tên", "candidate@example.test", "candidate@example.test", "REVIEWER")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT email_attempts FROM account_request_items WHERE request_id=2", Long.class)).isZero();
        var repo = new AccountRequestRepository(new Db(jdbc));
        assertThat(repo.unavailableEmails(List.of("OLD@example.test", "candidate@example.test", "free@example.test")))
                .containsExactlyInAnyOrder("OLD@example.test", "candidate@example.test");
        assertThatThrownBy(() -> jdbc.update(insert, 2, 2, "Họ", "Tên", "other@example.test", "other@example.test", "ENGINEER"))
                .isInstanceOf(DuplicateKeyException.class);

        var transaction = new TransactionTemplate(new DataSourceTransactionManager(ds));
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO account_requests(title,description,requested_by_user_id,file_name,file_content) VALUES (?,?,?,?,?)", "Rollback item", "Test", 1, "test.xlsx", new byte[]{3});
            Long requestId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            jdbc.update(insert, requestId, 2, "Họ", "Tên", "new@example.test", "new@example.test", "ENGINEER");
            jdbc.update(insert, requestId, 3, "Họ", "Tên", "candidate@example.test", "candidate@example.test", "ENGINEER");
        })).isInstanceOf(DuplicateKeyException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_requests", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_request_items WHERE personal_email='new@example.test'", Integer.class)).isZero();

        jdbc.execute("CREATE TABLE notifications (id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY, title VARCHAR(255) NOT NULL) ENGINE=InnoDB");
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            jdbc.update("INSERT INTO account_requests(title,description,requested_by_user_id,file_name,file_content) VALUES (?,?,?,?,?)", "Rollback notification", "Test", 1, "test.xlsx", new byte[]{4});
            Long requestId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            jdbc.update(insert, requestId, 2, "Họ", "Tên", "new@example.test", "new@example.test", "ENGINEER");
            jdbc.update("INSERT INTO notifications(title) VALUES (?)", (Object) null);
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_requests", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM account_request_items WHERE personal_email='new@example.test'", Integer.class)).isZero();
    }
}
