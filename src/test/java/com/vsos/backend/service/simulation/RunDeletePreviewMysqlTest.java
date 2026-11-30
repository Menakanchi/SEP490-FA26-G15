package com.vsos.backend.service.simulation;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.security.RunViewScope;
import com.vsos.backend.service.scenario.FamilyService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** MySQL demo rỗng, riêng biệt: không dùng database hoặc artifact của người dùng. */
@EnabledIfEnvironmentVariable(named = "VSOS_RUN_DELETE_DEMO_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:13321/vsos_run_delete_demo[?].*")
class RunDeletePreviewMysqlTest {
    @Test
    void previewAndHistoryCoverOwnershipReferencesAndRunsBeyondThirty() {
        var source = new DriverManagerDataSource(System.getenv("VSOS_RUN_DELETE_DEMO_URL"), "root", "");
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("vsos_run_delete_demo");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class)).isZero();
        jdbc.execute("CREATE TABLE scenarios (id BIGINT PRIMARY KEY, project_id BIGINT NOT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE simulation_runs (id BIGINT PRIMARY KEY, project_id BIGINT NOT NULL, scenario_id BIGINT NOT NULL, "
                + "status VARCHAR(20), purpose VARCHAR(20), simulator_type VARCHAR(20), baseline_run_id BIGINT, "
                + "regression_test_id BIGINT, optimization_trial_id BIGINT, created_by_user_id BIGINT, "
                + "aeb_version_id BIGINT, simulator_version VARCHAR(50), aeb_mode VARCHAR(10), error_message VARCHAR(255), queued_at DATETIME) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE regression_test_items (baseline_run_id BIGINT) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE analysis_results (worst_case_run_id BIGINT) ENGINE=InnoDB");
        jdbc.update("INSERT INTO scenarios VALUES (3,1),(4,2),(5,1)");
        jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,status,purpose,simulator_type,created_by_user_id) VALUES "
                + "(1,1,3,'FAILED','BASELINE','CARLA',7),(2,1,3,'STOPPED','BASELINE','CARLA',8),"
                + "(3,1,3,'FAILED','BASELINE','CARLA',7),(4,1,3,'FAILED','BASELINE','CARLA',7),"
                + "(5,1,3,'FAILED','BASELINE','CARLA',7),(6,1,3,'COMPLETED','BASELINE','CARLA',7),"
                + "(7,1,3,'FAILED','EVALUATION','CARLA',7),(8,1,3,'RUNNING','BASELINE','CARLA',7),"
                + "(9,2,4,'FAILED','BASELINE','CARLA',7),(150,1,3,'FAILED','BASELINE','CARLA',7),"
                + "(151,1,3,'STOPPED','BASELINE','CARLA',7)");
        jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,status,purpose,simulator_type,created_by_user_id,baseline_run_id) "
                + "VALUES (10,1,3,'COMPLETED','REGRESSION','KINEMATIC',7,3)");
        jdbc.update("INSERT INTO regression_test_items VALUES (4)");
        jdbc.update("INSERT INTO analysis_results VALUES (5),(150)");
        for (long id = 100; id < 140; id++) {
            jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,status,purpose,simulator_type,created_by_user_id) VALUES (?,1,3,'COMPLETED','BASELINE','CARLA',7)", id);
        }
        for (long id = 200; id < 240; id++) {
            jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,status,purpose,simulator_type,created_by_user_id) VALUES (?,1,5,'COMPLETED','BASELINE','CARLA',7)", id);
        }
        var runs = new RunService(new Db(jdbc), mock(Queries.class), mock(VehicSimProperties.class), mock(TaskExecutor.class),
                mock(ApplicationEventPublisher.class), mock(TransactionTemplate.class), mock(FamilyService.class), mock(com.vsos.backend.service.analysis.FailureAnalysisService.class));

        assertThat(runs.deletableCarlaBaselines(1, 3, 7, false)).containsEntry("deletable_count", 2L);
        assertThat(runs.deletableCarlaBaselines(1, 3, 8, false)).containsEntry("deletable_count", 1L);
        assertThat(runs.deletableCarlaBaselines(1, 3, 7, true)).containsEntry("deletable_count", 3L);
        assertThatThrownBy(() -> runs.deletableCarlaBaselines(1, 4, 7, false))
                .isInstanceOf(com.vsos.backend.common.Vs.NotFoundException.class);
        var history = runs.carlaRuns(RunViewScope.project(1));
        assertThat(history).hasSize(30).noneMatch(row -> ((Number) row.get("id")).longValue() == 1L);
        assertThat(history).allSatisfy(row -> assertThat(row).containsEntry("scenario_id", 5L));
        var familyHistory = runs.carlaRuns(RunViewScope.project(1), 3L);
        assertThat(familyHistory).hasSize(30).allSatisfy(row -> assertThat(row).containsEntry("scenario_id", 3L));
        assertThat(familyHistory).anySatisfy(row -> assertThat(row).containsEntry("id", 150L).containsEntry("has_references", true));
        assertThat(familyHistory).anySatisfy(row -> assertThat(row).containsEntry("id", 151L).containsEntry("has_references", false));
        var otherFamily = runs.carlaRuns(RunViewScope.project(1), 5L);
        assertThat(otherFamily).hasSize(30);
        assertThat(otherFamily.get(0)).containsEntry("id", 239L);
        assertThat(otherFamily.get(29)).containsEntry("id", 210L);
        assertThat(runs.carlaRuns(RunViewScope.own(1, 8), 3L)).singleElement().satisfies(row -> assertThat(row).containsEntry("id", 2L));
        assertThat(runs.carlaRuns(RunViewScope.project(1), 4L)).isEmpty();
        assertThat(runs.carlaRuns(RunViewScope.all(), 4L)).singleElement().satisfies(row -> assertThat(row).containsEntry("id", 9L));
    }
}
