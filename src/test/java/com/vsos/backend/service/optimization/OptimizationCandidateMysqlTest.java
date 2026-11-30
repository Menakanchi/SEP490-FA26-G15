package com.vsos.backend.service.optimization;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.service.aeb.AebService;
import com.vsos.backend.service.regression.RegressionService;
import com.vsos.backend.service.system.BootstrapService;
import com.vsos.backend.service.workspace.WorkspaceRoleRequestService;
import com.vsos.backend.service.workspace.WorkspaceService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Opt-in MySQL demo: real Spring transaction; regression dispatch is replaced with a controlled stub. */
@EnabledIfEnvironmentVariable(named="VSOS_OPT_DEMO_URL", matches="jdbc:mysql://127\\.0\\.0\\.1:13323/vsos_opt_demo[?].*")
@SpringBootTest(properties={"spring.config.import=optional:file:./target/opt-no-env.properties",
        "vehicsim.recover-on-startup=false", "vehicsim.video-storage.bucket=", "app.env=development"})
class OptimizationCandidateMysqlTest {
    private static final Path ROOT;
    static {
        try { ROOT=Files.createTempDirectory("vsos-opt-candidate-"); }
        catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll static void cleanup() throws Exception { FileSystemUtils.deleteRecursively(ROOT); }

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) throws Exception {
        String url=System.getenv("VSOS_OPT_DEMO_URL"), password=System.getenv("VSOS_OPT_DEMO_PASSWORD");
        var ds=new DriverManagerDataSource(url,"root",password);
        var jdbc=new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("vsos_opt_demo");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",Integer.class)).isZero();
        String ddl=Files.readString(Path.of("database/mysql/01_schema.sql"),StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ","CREATE DATABASE IF NOT EXISTS vsos_opt_demo ")
                .replace("USE vehicsim;","USE vsos_opt_demo;");
        try(var connection=ds.getConnection()) { ScriptUtils.executeSqlScript(connection,new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8))); }
        properties.add("spring.datasource.url",()->url);
        properties.add("spring.datasource.username",()->"root");
        properties.add("spring.datasource.password",()->password);
        properties.add("spring.data.redis.host",()->"127.0.0.1");
        properties.add("spring.data.redis.port",()->"16383");
        properties.add("vehicsim.data-root",ROOT::toString);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AebService aeb;
    @Autowired OptimizationService optimization;
    @Autowired BootstrapService bootstrap;
    @Autowired WorkspaceRoleRequestService roleRequests;
    @Autowired WorkspaceService workspaces;
    @MockBean RegressionService regression;

    @Test void managerRequestsRequireAdminDecisionAndRemainAtomic() {
        for (String role : new String[]{"ADMIN", "MANAGER", "EXPERIENCER"}) {
            jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,'unused',id,'Demo',? FROM roles WHERE code=?",
                    "role-" + role + "@example.invalid", role, role);
        }
        long admin = user("ADMIN"), manager = user("MANAGER"), member = user("EXPERIENCER");
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('Demo role workspace',?,?)", manager, admin);
        long workspace = jdbc.queryForObject("SELECT id FROM workspaces WHERE name='Demo role workspace'", Long.class);

        assertThatThrownBy(() -> workspaces.addMember(manager, "MANAGER", workspace, member, "ENGINEER"))
                .isInstanceOf(InvalidRequestException.class);
        long request = roleRequests.request(manager, workspace, member, "ENGINEER");
        assertThat(roleRequests.pending()).anySatisfy(item -> {
            assertThat(((Number) item.get("id")).longValue()).isEqualTo(request);
            assertThat(item.get("user_email")).isEqualTo("role-EXPERIENCER@example.invalid");
            assertThat(item.get("requested_role")).isEqualTo("ENGINEER");
        });
        assertThat(role(member)).isEqualTo("EXPERIENCER");
        assertThat(memberCount(workspace, member)).isZero();
        assertThatThrownBy(() -> roleRequests.request(manager, workspace, member, "REVIEWER"))
                .isInstanceOf(InvalidRequestException.class);
        jdbc.update("UPDATE users SET is_active=FALSE WHERE id=?", member);
        assertThatThrownBy(() -> roleRequests.decide(admin, request, true)).isInstanceOf(InvalidRequestException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM workspace_role_requests WHERE id=?", String.class, request)).isEqualTo("PENDING");
        assertThat(role(member)).isEqualTo("EXPERIENCER");
        assertThat(memberCount(workspace, member)).isZero();
        jdbc.update("UPDATE users SET is_active=TRUE WHERE id=?", member);
        roleRequests.decide(admin, request, true);
        assertThat(role(member)).isEqualTo("ENGINEER");
        assertThat(memberCount(workspace, member)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM workspace_role_requests WHERE id=?", String.class, request)).isEqualTo("APPROVED");
        assertThatThrownBy(() -> roleRequests.decide(admin, request, true)).isInstanceOf(InvalidRequestException.class);
        workspaces.removeMember(manager, "MANAGER", workspace, member);
        assertThat(role(member)).isEqualTo("ENGINEER");

        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT 'reviewer-demo@example.invalid','unused',id,'Demo','Reviewer' FROM roles WHERE code='EXPERIENCER'");
        long reviewer = jdbc.queryForObject("SELECT id FROM users WHERE email='reviewer-demo@example.invalid'", Long.class);
        long rejected = roleRequests.request(manager, workspace, reviewer, "REVIEWER");
        roleRequests.decide(admin, rejected, false);
        assertThat(role(reviewer)).isEqualTo("EXPERIENCER");
        assertThat(memberCount(workspace, reviewer)).isZero();
        long second = roleRequests.request(manager, workspace, reviewer, "REVIEWER");
        jdbc.execute("CREATE TRIGGER demo_fail_member BEFORE INSERT ON workspace_members FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='demo failure'");
        try {
            assertThatThrownBy(() -> roleRequests.decide(admin, second, true)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        } finally {
            jdbc.execute("DROP TRIGGER demo_fail_member");
        }
        assertThat(role(reviewer)).isEqualTo("EXPERIENCER");
        assertThat(memberCount(workspace, reviewer)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM workspace_role_requests WHERE id=?", String.class, second)).isEqualTo("PENDING");
        jdbc.update("UPDATE workspaces SET status='ARCHIVED' WHERE id=?", workspace);
        assertThatThrownBy(() -> roleRequests.decide(admin, second, true)).isInstanceOf(InvalidRequestException.class);
        assertThat(role(reviewer)).isEqualTo("EXPERIENCER");
        jdbc.update("UPDATE workspaces SET status='ACTIVE' WHERE id=?", workspace);
        roleRequests.decide(admin, second, true);
        assertThat(role(reviewer)).isEqualTo("REVIEWER");
        assertThat(memberCount(workspace, reviewer)).isEqualTo(1);
    }

    private long user(String role) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, "role-" + role + "@example.invalid");
    }
    private String role(long id) {
        return jdbc.queryForObject("SELECT r.code FROM users u JOIN roles r ON r.id=u.role_id WHERE u.id=?", String.class, id);
    }
    private int memberCount(long workspace, long user) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members WHERE workspace_id=? AND user_id=?", Integer.class, workspace, user);
    }

    @Test void onlyExplicitSelectionPromotesAndFailureRollsBack() {
        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT 'opt-demo@example.invalid','unused',id,'Demo','User' FROM roles WHERE code='ADMIN'");
        long user=jdbc.queryForObject("SELECT id FROM users WHERE email='opt-demo@example.invalid'",Long.class);
        long project=((Number)bootstrap.ensureDefaultProject(user).get("project_id")).longValue();
        long baseline=jdbc.queryForObject("SELECT id FROM aeb_versions WHERE project_id=? AND status='BASELINE'",Long.class,project);
        long vehicle=jdbc.queryForObject("SELECT carla_vehicle_model_id FROM projects WHERE id=?",Long.class,project);
        long draft=aeb.createCandidate(project,user,baseline,Map.of("TTC_THRESHOLD",2.0),"trial-a",null,"OPTIMIZATION");
        long untouched=aeb.createCandidate(project,user,baseline,Map.of("TTC_THRESHOLD",2.1),"trial-b",null,"OPTIMIZATION");
        long manual=aeb.createCandidate(project,user,baseline,Map.of("TTC_THRESHOLD",2.2),"manual",null);
        assertThat(status(draft)).isEqualTo("DRAFT");
        assertThat(status(untouched)).isEqualTo("DRAFT");
        assertThat(status(manual)).isEqualTo("CANDIDATE");

        jdbc.update("INSERT INTO scenarios(project_id,code,name,created_by_user_id) VALUES (?,'OPT','Demo',?)",project,user);
        long scenario=jdbc.queryForObject("SELECT id FROM scenarios WHERE project_id=? AND code='OPT'",Long.class,project);
        jdbc.update("INSERT INTO optimization_runs(project_id,scenario_id,base_aeb_version_id,carla_vehicle_model_id,simulator_version,name,search_space_json,objective_config_json,max_trials,status,created_by_user_id) VALUES (?,?,?,?,?,'demo','{}','{}',2,'COMPLETED',?)",project,scenario,baseline,vehicle,"vehicsim-kinematic-1.4",user);
        long run=jdbc.queryForObject("SELECT id FROM optimization_runs WHERE project_id=? AND name='demo'",Long.class,project);
        jdbc.update("INSERT INTO optimization_trials(project_id,optimization_run_id,trial_number,candidate_aeb_version_id,status,is_pareto_optimal,rms_jerk_mps3,impact_speed_mps,stopping_distance_m) VALUES (?,?,1,?,'COMPLETED',TRUE,1,0,10),(?,?,2,?,'COMPLETED',FALSE,1,0,10)",project,run,draft,project,run,untouched);
        long trial=jdbc.queryForObject("SELECT id FROM optimization_trials WHERE optimization_run_id=? AND trial_number=1",Long.class,run);
        long invalid=jdbc.queryForObject("SELECT id FROM optimization_trials WHERE optimization_run_id=? AND trial_number=2",Long.class,run);
        assertThatThrownBy(()->optimization.selectCandidateForVerification(project,run,invalid,user)).isInstanceOf(InvalidRequestException.class);
        assertThat(status(untouched)).isEqualTo("DRAFT");

        when(regression.createTest(eq(project),eq(user),eq(draft),eq(scenario),eq(true),eq(true),isNull(),anyString()))
                .thenAnswer(inv -> { assertThat(status(draft)).isEqualTo("CANDIDATE"); throw new InvalidRequestException("demo failure"); });
        assertThatThrownBy(()->optimization.selectCandidateForVerification(project,run,trial,user)).hasMessageContaining("demo failure");
        assertThat(status(draft)).isEqualTo("DRAFT");
        reset(regression);
        when(regression.createTest(eq(project),eq(user),eq(draft),eq(scenario),eq(true),eq(true),isNull(),anyString()))
                .thenAnswer(inv -> {
                    assertThat(status(draft)).isEqualTo("CANDIDATE");
                    jdbc.update("INSERT INTO regression_tests(project_id,scenario_id,baseline_aeb_version_id,candidate_aeb_version_id,carla_vehicle_model_id,simulator_version,pass_criteria_json,created_by_user_id) VALUES (?,?,?,?,?,?,'{}',?)",project,scenario,baseline,draft,vehicle,"vehicsim-kinematic-1.4",user);
                    return jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
                });
        long test=((Number)optimization.selectCandidateForVerification(project,run,trial,user).get("regression_test_id")).longValue();
        assertThat(status(draft)).isEqualTo("CANDIDATE");
        assertThat(status(untouched)).isEqualTo("DRAFT");
        assertThat(((Number)optimization.selectCandidateForVerification(project,run,trial,user).get("regression_test_id")).longValue()).isEqualTo(test);
        verify(regression,times(1)).createTest(eq(project),eq(user),eq(draft),eq(scenario),eq(true),eq(true),isNull(),anyString());
    }

    private String status(long id) { return jdbc.queryForObject("SELECT status FROM aeb_versions WHERE id=?",String.class,id); }
}
