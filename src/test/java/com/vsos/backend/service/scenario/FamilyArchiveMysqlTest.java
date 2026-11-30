package com.vsos.backend.service.scenario;

import com.vsos.backend.repository.common.Db;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.*;

/** Chỉ chạy với schema MySQL rỗng, riêng cho thử nghiệm; không dùng DB ứng dụng. */
@EnabledIfEnvironmentVariable(named = "VSOS_ARCHIVE_QA_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_archive_qa_test\\?.*")
class FamilyArchiveMysqlTest {
    @Test
    void archivedParentsBlockDeletionAndWorkspaceLockLastsUntilCommit() throws Exception {
        var source = new DriverManagerDataSource(System.getenv("VSOS_ARCHIVE_QA_URL"), "root", "");
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("vsos_archive_qa_test");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()", Integer.class)).isZero();
        jdbc.execute("CREATE TABLE workspaces (id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE projects (id BIGINT PRIMARY KEY, status VARCHAR(16) NOT NULL, workspace_id BIGINT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE scenarios (id BIGINT PRIMARY KEY, project_id BIGINT NOT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE scenario_versions (id BIGINT PRIMARY KEY, scenario_id BIGINT NOT NULL, parent_version_id BIGINT NULL) ENGINE=InnoDB");
        for (String table : new String[]{"simulation_runs", "analysis_results", "optimization_runs", "regression_tests"})
            jdbc.execute("CREATE TABLE " + table + " (id BIGINT PRIMARY KEY, project_id BIGINT NOT NULL, scenario_id BIGINT NOT NULL) ENGINE=InnoDB");
        jdbc.update("INSERT INTO workspaces VALUES (1,'ACTIVE'),(2,'ARCHIVED')");
        jdbc.update("INSERT INTO projects VALUES (1,'ACTIVE',1),(2,'ARCHIVED',1),(3,'ACTIVE',2)");
        jdbc.update("INSERT INTO scenarios VALUES (11,1),(12,2),(13,3)");
        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        var service = new FamilyService(new Db(jdbc));
        for (long project : new long[]{2, 3}) {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> service.deleteFamily(project, project + 10)))
                    .isInstanceOf(ResponseStatusException.class).hasMessageContaining("409");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scenarios", Integer.class)).isEqualTo(3);

        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var updateStarted = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var deletion = pool.submit(() -> tx.executeWithoutResult(status -> {
                service.deleteFamily(1, 11);
                locked.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test release timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }));
            assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();
            var archive = pool.submit(() -> { updateStarted.countDown(); return jdbc.update("UPDATE workspaces SET status='ARCHIVED' WHERE id=1"); });
            assertThat(updateStarted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> archive.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            release.countDown();
            deletion.get(5, TimeUnit.SECONDS);
            assertThat(archive.get(5, TimeUnit.SECONDS)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scenarios WHERE id IN (12,13)", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scenarios WHERE id=11", Integer.class)).isZero();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }
}
