package com.vsos.backend.security;

import com.vsos.backend.common.Json;
import com.vsos.backend.service.system.BootstrapService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in HTTP/JWT test against an empty loopback MySQL database and a dedicated Redis. */
@EnabledIfEnvironmentVariable(named="VSOS_ENGINEER_MYSQL_URL", matches="jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_engineer_demo[?].*")
@EnabledIfEnvironmentVariable(named="VSOS_ENGINEER_REDIS_PORT", matches="[0-9]+")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "spring.config.import=optional:file:./target/engineer-no-env.properties",
        "vehicsim.recover-on-startup=false", "vehicsim.video-storage.bucket=", "spring.data.redis.host=127.0.0.1",
        "app.env=development", "app.auth.login-attempts-per-ip=100"})
class EngineerProjectPermissionsMysqlTest {
    private static final String PASSWORD="Engineer-demo-only-2026!";
    private static final String BASE="/api/v1/vehicsim";
    private static final Path ROOT;
    static {
        try { ROOT=Files.createTempDirectory("vsos-engineer-root-"); }
        catch(Exception e) { throw new ExceptionInInitializerError(e); }
    }

    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {
        String url=System.getenv("VSOS_ENGINEER_MYSQL_URL"), password=System.getenv("VSOS_ENGINEER_MYSQL_PASSWORD");
        var ds=new DriverManagerDataSource(url,"root",password);
        var jdbc=new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("vsos_engineer_demo");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",Integer.class)).isZero();
        String ddl=Files.readString(Path.of("database/mysql/01_schema.sql"),StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ","CREATE DATABASE IF NOT EXISTS vsos_engineer_demo ")
                .replace("USE vehicsim;","USE vsos_engineer_demo;");
        try(var c=ds.getConnection()){ScriptUtils.executeSqlScript(c,new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8)));}
        p.add("spring.datasource.url",()->url); p.add("spring.datasource.username",()->"root"); p.add("spring.datasource.password",()->password);
        p.add("spring.data.redis.port",()->System.getenv("VSOS_ENGINEER_REDIS_PORT"));
        p.add("vehicsim.data-root",ROOT::toString);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired BootstrapService bootstrap;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @AfterAll static void cleanup() throws Exception { FileSystemUtils.deleteRecursively(ROOT); }

    private long user(String email,String role) {
        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,?,id,'Demo','User' FROM roles WHERE code=?",email,encoder.encode(PASSWORD),role);
        return jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email);
    }
    private HttpResponse<String> request(String method,String path,String token,Long project,Object body,int expected) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(20)).header("Content-Type","application/json");
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(project!=null)b.header("X-VehicSim-Project",project.toString());
        var response=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(Json.write(body))).build(),HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s",method,path,response.body()).isEqualTo(expected);
        return response;
    }
    private Map<String,Object> json(String method,String path,String token,Long project,Object body,int expected) throws Exception {
        return Json.parseMap(request(method,path,token,project,body,expected).body());
    }
    private String login(String email) throws Exception { return json("POST","/api/v1/auth/login",null,null,Json.obj("email",email,"password",PASSWORD),200).get("access_token").toString(); }
    private static long id(Map<String,Object> m) { return ((Number)m.get("id")).longValue(); }

    @Test
    @EnabledIfEnvironmentVariable(named="VSOS_ENGINEER_UI_URL", matches="http://localhost:3000")
    void realBrowserManagerEngineerAndAdminWorkflows() throws Exception {
        long admin=user("live-admin@example.invalid","ADMIN"), manager=user("live-manager@example.invalid","MANAGER"),
                other=user("live-other-manager@example.invalid","MANAGER"), sentinelMember=user("live-sentinel@example.invalid","ENGINEER");
        bootstrap.ensureDefaultProject(admin);
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('Untouched live workspace',?,?)",other,admin);
        long sentinelWorkspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name='Untouched live workspace'",Long.class);
        jdbc.update("INSERT INTO workspace_members(workspace_id,user_id) VALUES (?,?)",sentinelWorkspace,sentinelMember);
        jdbc.update("INSERT INTO projects(workspace_id,name,created_by_user_id) VALUES (?,'Untouched live project',?)",sentinelWorkspace,admin);
        long sentinel=jdbc.queryForObject("SELECT id FROM projects WHERE name='Untouched live project'",Long.class);
        for(int index=0;index<2;index++) {
            jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES (?,?,?)","Live workspace "+index,manager,admin);
            long workspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name=?",Long.class,"Live workspace "+index);
            Path log=ROOT.resolve("project-browser-"+index+".log");
            var process=new ProcessBuilder("node","tests/workspace-project-live-ui.mjs").directory(Path.of("frontend").toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            process.environment().put("VSOS_PROJECT_UI_BACKEND","http://127.0.0.1:"+port);
            process.environment().put("VSOS_PROJECT_UI_WORKSPACE",Long.toString(workspace));
            process.environment().put("VSOS_PROJECT_UI_INDEX",Integer.toString(index));
            process.environment().put("VSOS_PROJECT_UI_WIDTH",index==0?"1440":"320");
            Process browser=process.start();
            if(!browser.waitFor(180,TimeUnit.SECONDS)) { browser.destroyForcibly(); throw new AssertionError("Project browser demo timed out"); }
            assertThat(browser.exitValue()).as("project browser %s: %s",index,Files.readString(log)).isZero();
            System.out.print(Files.readString(log));
            long engineer=jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,"live-engineer-"+index+"@example.invalid");
            assertThat(jdbc.queryForObject("SELECT r.code FROM users u JOIN roles r ON r.id=u.role_id WHERE u.email=?",
                    String.class,"live-created-admin-"+index+"@example.invalid")).isEqualTo("ADMIN");
            long project=jdbc.queryForObject("SELECT id FROM projects WHERE workspace_id=? AND name=?",Long.class,workspace,"UI project "+index+" sửa");
            assertThat(jdbc.queryForObject("SELECT created_by_user_id FROM projects WHERE id=?",Long.class,project)).isEqualTo(manager);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members WHERE workspace_id=? AND user_id=?",Integer.class,workspace,engineer)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_tasks WHERE project_id=? AND assigned_to_user_id=?",Integer.class,project,engineer)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT name FROM projects WHERE id=?",String.class,sentinel)).isEqualTo("Untouched live project");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members WHERE workspace_id=? AND user_id=?",Integer.class,sentinelWorkspace,sentinelMember)).isEqualTo(1);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="VSOS_ENGINEER_UI_URL", matches="http://localhost:3000")
    void managerAddsExistingRolesThroughRealBrowser() throws Exception {
        long admin=user("member-admin@example.invalid","ADMIN"), manager=user("member-manager@example.invalid","MANAGER"),
                other=user("member-other@example.invalid","ENGINEER");
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('Untouched demo workspace',?,?)",manager,admin);
        long untouched=jdbc.queryForObject("SELECT id FROM workspaces WHERE name='Untouched demo workspace'",Long.class);
        jdbc.update("INSERT INTO workspace_members(workspace_id,user_id) VALUES (?,?)",untouched,other);
        for (int i=0;i<2;i++) {
            long engineer=user("member-engineer-"+i+"@example.invalid","ENGINEER"),
                    reviewer=user("member-reviewer-"+i+"@example.invalid","REVIEWER");
            jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES (?, ?, ?)","Member demo "+i,manager,admin);
            long workspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name=?",Long.class,"Member demo "+i);
            Path log=ROOT.resolve("member-browser-"+i+".log");
            var process=new ProcessBuilder("node","tests/workspace-member-live-ui.mjs").directory(Path.of("frontend").toFile())
                    .redirectErrorStream(true).redirectOutput(log.toFile());
            process.environment().put("VSOS_MEMBER_UI_BACKEND","http://127.0.0.1:"+port);
            process.environment().put("VSOS_MEMBER_UI_WORKSPACE",Long.toString(workspace));
            process.environment().put("VSOS_MEMBER_UI_INDEX",Integer.toString(i));
            process.environment().put("VSOS_MEMBER_UI_WIDTH",i==0?"1440":"320");
            Process browser=process.start();
            if(!browser.waitFor(180,TimeUnit.SECONDS)) { browser.destroyForcibly(); throw new AssertionError("Browser demo timed out"); }
            assertThat(browser.exitValue()).as("member browser %s: %s",i,Files.readString(log)).isZero();
            for(long member:List.of(engineer,reviewer)) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members WHERE workspace_id=? AND user_id=?",Integer.class,workspace,member)).isZero();
                assertThat(jdbc.queryForObject("SELECT r.code FROM users u JOIN roles r ON r.id=u.role_id WHERE u.id=?",String.class,member))
                        .isEqualTo(member==engineer?"ENGINEER":"REVIEWER");
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_members WHERE workspace_id=? AND user_id=?",Integer.class,untouched,other)).isEqualTo(1);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="VSOS_ENGINEER_UI_URL", matches="http://localhost:3000")
    void browserDeletesCarlaBaselinesAgainstRealDemoBackend() throws Exception {
        long admin=user("ui-run-admin@example.invalid","ADMIN"), engineer=user("ui-run-engineer@example.invalid","ENGINEER"),
                colleague=user("ui-run-colleague@example.invalid","ENGINEER");
        long project=((Number)bootstrap.ensureDefaultProject(admin).get("project_id")).longValue();
        long workspace=jdbc.queryForObject("SELECT workspace_id FROM projects WHERE id=?",Long.class,project);
        jdbc.update("INSERT INTO workspace_members(workspace_id,user_id) VALUES (?,?),(?,?)",workspace,engineer,workspace,colleague);
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('UI foreign workspace',?,?)",admin,admin);
        long foreignWorkspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name='UI foreign workspace'",Long.class);
        jdbc.update("INSERT INTO projects(workspace_id,name,created_by_user_id) VALUES (?,'UI foreign project',?)",foreignWorkspace,admin);
        long foreign=jdbc.queryForObject("SELECT id FROM projects WHERE name='UI foreign project'",Long.class);
        jdbc.update("INSERT INTO aeb_versions(id,project_id,version_no,source,status,created_by_user_id) VALUES (92000,?,1,'MANUAL','BASELINE',?)",foreign,admin);
        long aeb=jdbc.queryForObject("SELECT id FROM aeb_versions WHERE project_id=? AND status='BASELINE' LIMIT 1",Long.class,project);
        for(long[] scenario:new long[][]{{91000,project},{91001,project},{91002,project},{92000,foreign}}) {
            jdbc.update("INSERT INTO scenarios(id,project_id,code,name,created_by_user_id) VALUES (?,?,?, ?,?)",scenario[0],scenario[1],"U"+scenario[0],"UI demo "+scenario[0],admin);
            jdbc.update("INSERT INTO scenario_versions(id,scenario_id,version_no,source,scenario_ir_json,created_by_user_id) VALUES (?,?,1,'MANUAL','{}',?)",scenario[0],scenario[0],admin);
        }
        for(int index=0;index<2;index++) {
            long family=91000+index, first=91100+index*10;
            for(int n=0;n<5;n++) insertDemoRun(first+n,project,family,aeb,n==2?colleague:engineer,n==1?"STOPPED":n==3?"COMPLETED":"FAILED");
            jdbc.update("INSERT INTO analysis_results(project_id,analysis_type,title,summary_json,worst_case_run_id,created_by_user_id) VALUES (?,'BASELINE_DATASET','UI reference','{}',?,?)",project,first+4,engineer);
        }
        for(long run=91200;run<91235;run++) insertDemoRun(run,project,91002,aeb,engineer,"COMPLETED");
        insertDemoRun(91999,foreign,92000,92000,engineer,"FAILED");
        assertThat(request("GET","/v3/api-docs",null,null,null,200).body()).contains("chủ project quản lý và làm việc, kể cả sau khi đổi role");
        String token=login("ui-run-engineer@example.invalid");
        var filtered=Json.parseList(request("GET",BASE+"/carla/runs?scenario_id=91000",token,project,null,200).body());
        assertThat(filtered).hasSize(5).allSatisfy(row -> assertThat(Json.asMap(row)).containsEntry("scenario_id",91000));
        var unfiltered=Json.parseList(request("GET",BASE+"/carla/runs",token,project,null,200).body());
        assertThat(unfiltered).hasSize(30).allSatisfy(row -> assertThat(Json.asMap(row)).containsEntry("scenario_id",91002));
        assertThat(Json.parseList(request("GET",BASE+"/carla/runs?scenario_id=92000&project_id="+foreign,token,project,null,200).body())).isEmpty();
        for(int index=0;index<2;index++) {
            long first=91100+index*10;
            Path browserLog=ROOT.resolve("browser-"+index+".log");
            var process=new ProcessBuilder("node","tests/carla-delete-live-ui.mjs").directory(Path.of("frontend").toFile())
                    .redirectErrorStream(true).redirectOutput(browserLog.toFile());
            process.environment().put("VSOS_ENGINEER_UI_BACKEND","http://127.0.0.1:"+port);
            process.environment().put("VSOS_ENGINEER_UI_TOKEN",token);
            process.environment().put("VSOS_ENGINEER_UI_PROJECT",Long.toString(project));
            process.environment().put("VSOS_ENGINEER_UI_FAMILY",Long.toString(91000+index));
            process.environment().put("VSOS_ENGINEER_UI_RUN",Long.toString(first));
            process.environment().put("VSOS_ENGINEER_UI_WIDTH",index==0?"1440":"320");
            Process browser=process.start();
            if(!browser.waitFor(120,TimeUnit.SECONDS)) { browser.destroyForcibly(); throw new AssertionError("Browser demo timed out"); }
            assertThat(browser.exitValue()).as("browser demo at width %s: %s",index==0?1440:320,Files.readString(browserLog)).isZero();
            for(long removed:List.of(first,first+1)) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM simulation_runs WHERE id=?",Integer.class,removed)).isZero();
                assertThat(ROOT.resolve("runs/"+removed)).doesNotExist();
            }
            for(long kept:List.of(first+2,first+3,first+4,91999L)) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM simulation_runs WHERE id=?",Integer.class,kept)).isEqualTo(1);
                assertThat(ROOT.resolve("runs/"+kept+"/result.txt")).hasContent("ui-isolated-"+kept);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM simulation_runs WHERE scenario_id=91002",Integer.class)).isEqualTo(35);
        }
    }

    private void insertDemoRun(long id,long project,long family,long aeb,long owner,String status) throws Exception {
        jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,scenario_version_id,carla_vehicle_model_id,aeb_version_id,simulator_type,simulator_version,purpose,status,verdict,collision_occurred,random_seed,created_by_user_id) VALUES (?,?,?,?,(SELECT MIN(id) FROM carla_vehicle_models),?,'CARLA','carla-demo-only','BASELINE',?,'PASS',FALSE,1,?)",id,project,family,family,aeb,status,owner);
        Files.createDirectories(ROOT.resolve("runs/"+id));
        Files.writeString(ROOT.resolve("runs/"+id+"/result.txt"),"ui-isolated-"+id);
    }

    @Test void engineerDeletesOnlyOwnUnreferencedFailedOrStoppedCarlaBaselines() throws Exception {
        long admin=user("run-admin@example.invalid","ADMIN"), engineer=user("run-engineer@example.invalid","ENGINEER"),
                colleague=user("run-colleague@example.invalid","ENGINEER"), reviewer=user("run-reviewer@example.invalid","REVIEWER"),
                outsider=user("run-outsider@example.invalid","ENGINEER");
        long project=((Number)bootstrap.ensureDefaultProject(admin).get("project_id")).longValue();
        long workspace=jdbc.queryForObject("SELECT workspace_id FROM projects WHERE id=?",Long.class,project);
        for(long member:List.of(engineer,colleague,reviewer)) jdbc.update("INSERT INTO workspace_members(workspace_id,user_id) VALUES (?,?)",workspace,member);
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('Run foreign workspace',?,?)",admin,admin);
        long foreignWorkspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name='Run foreign workspace'",Long.class);
        jdbc.update("INSERT INTO projects(workspace_id,name,created_by_user_id) VALUES (?,'Run foreign project',?)",foreignWorkspace,admin);
        long foreignProject=jdbc.queryForObject("SELECT id FROM projects WHERE name='Run foreign project'",Long.class);
        jdbc.update("INSERT INTO aeb_versions(id,project_id,version_no,source,status,created_by_user_id) VALUES (90002,?,1,'MANUAL','BASELINE',?)",foreignProject,admin);
        long aeb=jdbc.queryForObject("SELECT id FROM aeb_versions WHERE project_id=? AND status='BASELINE' LIMIT 1",Long.class,project);
        for(long[] row:new long[][]{{90001,project},{90002,foreignProject}}) {
            jdbc.update("INSERT INTO scenarios(id,project_id,code,name,created_by_user_id) VALUES (?,?,?, ?,?)",row[0],row[1],"D"+row[0],"Run demo "+row[0],admin);
            jdbc.update("INSERT INTO scenario_versions(id,scenario_id,version_no,source,scenario_ir_json,created_by_user_id) VALUES (?,?,1,'MANUAL','{}',?)",row[0],row[0],admin);
        }
        for(long[] run:new long[][]{{90001,project,90001,aeb,engineer},{90002,project,90001,aeb,engineer},
                {90003,project,90001,aeb,colleague},{90004,project,90001,aeb,engineer},
                {90005,project,90001,aeb,engineer},{90006,foreignProject,90002,90002,engineer}}) {
            String status=run[0]==90002?"STOPPED":run[0]==90004?"COMPLETED":"FAILED";
            jdbc.update("INSERT INTO simulation_runs(id,project_id,scenario_id,scenario_version_id,carla_vehicle_model_id,aeb_version_id,simulator_type,simulator_version,purpose,status,verdict,collision_occurred,random_seed,created_by_user_id) VALUES (?,?,?,?,(SELECT MIN(id) FROM carla_vehicle_models),?,'CARLA','carla-demo-only','BASELINE',?,'PASS',FALSE,1,?)",run[0],run[1],run[2],run[2],run[3],status,run[4]);
            Files.createDirectories(ROOT.resolve("runs/"+run[0]));
            Files.writeString(ROOT.resolve("runs/"+run[0]+"/result.txt"),"isolated-"+run[0]);
        }
        jdbc.update("INSERT INTO analysis_results(project_id,analysis_type,title,summary_json,worst_case_run_id,created_by_user_id) VALUES (?,'BASELINE_DATASET','Reference','{}',90005,?)",project,engineer);
        String token=login("run-engineer@example.invalid"), reviewerToken=login("run-reviewer@example.invalid"), outsiderToken=login("run-outsider@example.invalid");
        String family=BASE+"/families/90001/carla-baselines/deletable";
        assertThat(json("GET",family,token,project,null,200)).containsEntry("deletable_count",2);
        request("GET",family,reviewerToken,project,null,403);
        request("GET",family,outsiderToken,project,null,404);
        request("DELETE",BASE+"/runs/90003",token,project,null,403);
        request("DELETE",BASE+"/runs/90004",token,project,null,409);
        request("DELETE",BASE+"/runs/90005",token,project,null,409);
        request("DELETE",BASE+"/runs/90002",reviewerToken,project,null,403);
        request("DELETE",BASE+"/runs/90006",token,foreignProject,null,404);
        assertThat(json("DELETE",BASE+"/runs/90001",token,project,null,200)).containsEntry("deleted",true);
        assertThat(ROOT.resolve("runs/90001")).doesNotExist();
        assertThat(json("GET",family,token,project,null,200)).containsEntry("deletable_count",1);
        var deleted=json("DELETE",BASE+"/families/90001/baseline-runs?simulator_type=CARLA",token,project,null,200);
        assertThat(deleted).containsEntry("deleted",1).containsEntry("skipped_not_owner",1).containsEntry("skipped_in_use",1);
        assertThat(ROOT.resolve("runs/90002")).doesNotExist();
        for(long kept:List.of(90003L,90004L,90005L,90006L)) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM simulation_runs WHERE id=?",Integer.class,kept)).isEqualTo(1);
            assertThat(ROOT.resolve("runs/"+kept+"/result.txt")).hasContent("isolated-"+kept);
        }
        assertThat(json("GET",family,token,project,null,200)).containsEntry("deletable_count",0);
        jdbc.update("UPDATE workspaces SET status='ARCHIVED' WHERE id=?",workspace);
        request("DELETE",BASE+"/runs/90003",token,project,null,409);
        assertThat(ROOT.resolve("runs/90003/result.txt")).hasContent("isolated-90003");
        jdbc.update("UPDATE workspaces SET status='ACTIVE' WHERE id=?",workspace);
    }

    @Test void membershipControlsWorkspaceProjectsAndPersonalOwnerRetainsRights() throws Exception {
        long admin=user("eng-admin@example.invalid","ADMIN"), manager=user("eng-manager@example.invalid","MANAGER"),
                otherManager=user("eng-other-manager@example.invalid","MANAGER"), member=user("eng-member@example.invalid","ENGINEER"),
                creator=user("eng-creator@example.invalid","ENGINEER"), outsider=user("eng-outsider@example.invalid","ENGINEER"),
                newcomer=user("eng-new-member@example.invalid","ENGINEER");
        long team=((Number)bootstrap.ensureDefaultProject(admin).get("project_id")).longValue();
        long workspace=jdbc.queryForObject("SELECT workspace_id FROM projects WHERE id=?",Long.class,team);
        jdbc.update("UPDATE workspaces SET manager_id=? WHERE id=?",manager,workspace);
        jdbc.update("INSERT INTO workspace_members(workspace_id,user_id,added_by_user_id) VALUES (?,?,?),(?,?,?)",workspace,member,admin,workspace,creator,admin);
        jdbc.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES ('Foreign workspace',?,?)",admin,admin);
        long otherWorkspace=jdbc.queryForObject("SELECT id FROM workspaces WHERE name='Foreign workspace'",Long.class);
        jdbc.update("INSERT INTO projects(workspace_id,name,created_by_user_id) VALUES (?,'Foreign project',?)",otherWorkspace,admin);
        long foreign=jdbc.queryForObject("SELECT id FROM projects WHERE name='Foreign project'",Long.class);
        jdbc.update("INSERT INTO projects(name,created_by_user_id) VALUES ('Prior personal project',?)",member);
        long personal=jdbc.queryForObject("SELECT id FROM projects WHERE name='Prior personal project'",Long.class);
        String memberToken=login("eng-member@example.invalid"),creatorToken=login("eng-creator@example.invalid"),outsiderToken=login("eng-outsider@example.invalid"),
                managerToken=login("eng-manager@example.invalid"), otherManagerToken=login("eng-other-manager@example.invalid"),
                adminToken=login("eng-admin@example.invalid");

        var memberProjects=Json.asList(json("GET",BASE+"/projects",memberToken,null,null,200).get("items")).stream().map(Json::asMap).map(EngineerProjectPermissionsMysqlTest::id).toList();
        assertThat(memberProjects).contains(team,personal).doesNotContain(foreign);
        var outsiderProjects=Json.asList(json("GET",BASE+"/projects",outsiderToken,null,null,200).get("items"));
        assertThat(outsiderProjects).isEmpty();
        request("GET",BASE+"/context",memberToken,team,null,200);
        request("GET",BASE+"/context",memberToken,foreign,null,404);
        request("GET",BASE+"/context",outsiderToken,team,null,404);
        request("GET",BASE+"/projects/"+personal,memberToken,null,null,200);
        request("GET",BASE+"/projects/"+team,memberToken,null,null,403);
        request("POST",BASE+"/projects",outsiderToken,null,Json.obj("name","Denied","workspace_id",workspace),403);
        request("POST",BASE+"/projects",creatorToken,null,Json.obj("name","Denied engineer","workspace_id",workspace),403);
        String managed=BASE+"/workspaces/"+workspace+"/projects";
        request("POST",managed,creatorToken,null,Json.obj("name","Denied engineer"),403);
        request("POST",managed,otherManagerToken,null,Json.obj("name","Denied other manager"),403);
        long created=id(json("POST",managed,managerToken,null,Json.obj("name","Manager created"),201));
        request("POST",BASE+"/workspaces/"+workspace+"/members",managerToken,null,Json.obj("user_id",newcomer,"role","ENGINEER"),201);
        request("POST",BASE+"/workspaces/"+workspace+"/tasks",managerToken,null,
                Json.obj("title","Demo task","project_id",created,"assignee_id",newcomer),201);
        request("POST",BASE+"/workspaces/"+workspace+"/tasks",creatorToken,null,
                Json.obj("title","Denied task","project_id",created,"assignee_id",newcomer),403);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM workspace_tasks WHERE project_id=? AND assigned_to_user_id=?",Integer.class,created,newcomer)).isEqualTo(1);
        jdbc.update("INSERT INTO task_reports(project_id,submitted_by_user_id,report_title,report_content,status) VALUES (?,?,'Demo report','Keep report','SUBMITTED')",created,newcomer);
        request("DELETE",managed+"/"+created,managerToken,null,Json.obj("confirm_name","Manager created"),409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM task_reports WHERE project_id=?",Integer.class,created)).isEqualTo(1);
        request("GET",BASE+"/context",memberToken,created,null,200);
        request("PATCH",BASE+"/projects/"+created,creatorToken,null,Json.obj("name","Changed"),403);
        request("POST",BASE+"/projects/"+created+"/archive",creatorToken,null,null,403);
        request("DELETE",BASE+"/projects/"+created,creatorToken,null,Json.obj("confirm_name","Manager created"),403);
        request("POST",BASE+"/projects/"+created+"/regressions/999/adopt",creatorToken,null,Json.obj("reason","Demo","confirmed",true),403);
        request("DELETE",BASE+"/projects/"+personal,outsiderToken,null,Json.obj("confirm_name","Prior personal project"),403);
        request("DELETE",BASE+"/projects/"+personal,memberToken,null,Json.obj("confirm_name","Prior personal project"),204); // ADR-076
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM projects WHERE id IN (?,?,?,?)",Integer.class,team,foreign,personal,created)).isEqualTo(3);
        request("PATCH",managed+"/"+team,managerToken,null,Json.obj("name","Legacy project renamed"),200);
        request("PATCH",managed+"/"+created,otherManagerToken,null,Json.obj("name","Wrong manager"),403);
        request("PATCH",managed+"/"+foreign,managerToken,null,Json.obj("name","Wrong workspace"),404);
        request("POST",managed+"/"+created+"/archive",managerToken,null,null,200);
        request("POST",managed+"/"+created+"/unarchive",managerToken,null,null,200);
        long disposable=id(json("POST",managed,managerToken,null,Json.obj("name","Delete demo only"),201));
        long detachedTask=id(json("POST",BASE+"/workspaces/"+workspace+"/tasks",managerToken,null,
                Json.obj("title","Task retained","project_id",disposable,"assignee_id",newcomer),201));
        request("DELETE",managed+"/"+disposable,otherManagerToken,null,Json.obj("confirm_name","Delete demo only"),403);
        request("DELETE",managed+"/"+disposable,managerToken,null,Json.obj("confirm_name","Delete demo only"),204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM projects WHERE id=?",Integer.class,disposable)).isZero();
        assertThat(jdbc.queryForObject("SELECT project_id FROM workspace_tasks WHERE id=?",Long.class,detachedTask)).isNull();
        var newAccount=Json.obj("email","admin-created@example.invalid","last_name","Demo","first_name","New",
                "role","ENGINEER","is_active",true,"password",PASSWORD);
        request("POST",BASE+"/admin/users",managerToken,null,newAccount,403);
        request("POST",BASE+"/admin/users",adminToken,null,newAccount,201);
        assertThat(login("admin-created@example.invalid")).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT name FROM projects WHERE id=?",String.class,created)).isEqualTo("Manager created");
        assertThat(jdbc.queryForObject("SELECT name FROM projects WHERE id=?",String.class,foreign)).isEqualTo("Foreign project");
    }
}
