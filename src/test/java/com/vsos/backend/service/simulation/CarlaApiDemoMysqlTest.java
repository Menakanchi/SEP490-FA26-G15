package com.vsos.backend.service.simulation;

import com.vsos.backend.common.Json;
import com.vsos.backend.service.system.BootstrapService;
import com.vsos.backend.service.auth.AvatarService;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in, disposable loopback database and a dedicated real CARLA server on port 22000 only. */
@EnabledIfEnvironmentVariable(named="VSOS_CARLA_API_DEMO_URL", matches="jdbc:mysql://127\\.0\\.0\\.1:13317/vsos_carla_api_demo[?].*")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "spring.config.import=optional:file:./target/carla-api-no-env.properties",
    "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=16380",
    "vehicsim.simulator=carla-xosc", "vehicsim.carla-version=0.9.16", "vehicsim.run-mode=async",
    "vehicsim.recover-on-startup=false", "vehicsim.simulation-timeout-s=300",
    "vehicsim.data-root=./target/carla-api-isolated-demo-third", "app.auth.login-attempts-per-ip=100",
    "vehicsim.video-storage.bucket=", "app.env=development"
})
class CarlaApiDemoMysqlTest {
    @DynamicPropertySource static void demo(DynamicPropertyRegistry properties) throws Exception {
        assertThat(Files.notExists(Path.of("target/carla-api-isolated-demo-third"))).as("Demo output must be absent before testing").isTrue();
        String url=System.getenv("VSOS_CARLA_API_DEMO_URL");
        var ds=new DriverManagerDataSource(url,"root","vsos-demo-only");
        var jdbc=new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("vsos_carla_api_demo");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()",Integer.class)).isZero();
        String ddl=Files.readString(Path.of("database/mysql/01_schema.sql"),StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ","CREATE DATABASE IF NOT EXISTS vsos_carla_api_demo ")
                .replace("USE vehicsim;","USE vsos_carla_api_demo;");
        try(var connection=ds.getConnection()) { ScriptUtils.executeSqlScript(connection,new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8))); }
        String python=Path.of("worker/.venv-carla/Scripts/python.exe").toAbsolutePath().toString();
        String script=Path.of("worker/run_xosc.py").toAbsolutePath().toString();
        properties.add("spring.datasource.url",()->url);
        properties.add("spring.datasource.username",()->"root");
        properties.add("spring.datasource.password",()->"vsos-demo-only");
        properties.add("vehicsim.carla-command",()->Json.write(List.of(python,script,"--host","127.0.0.1","--port","22000","--camera","--no-hud")));
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired BootstrapService bootstrap;
    @Autowired PasswordEncoder encoder;
    @Autowired AvatarService avatars;
    @Autowired PlatformTransactionManager transactionManager;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final String P="/api/v1/vehicsim", PASSWORD="Fixture-only-2026!";

    private long user(String email,String role) {
        jdbc.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,?,id,'Demo','User' FROM roles WHERE code=?",email,encoder.encode(PASSWORD),role);
        return jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email);
    }
    private HttpResponse<byte[]> request(String method,String path,String token,Long project,Object data,int expected) throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(30));
        if(token!=null) b.header("Authorization","Bearer "+token);
        if(project!=null) b.header("X-VehicSim-Project",project.toString());
        b.header("Content-Type","application/json");
        var res=http.send(b.method(method,data==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(Json.write(data))).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertThat(res.statusCode()).as("%s %s: %s",method,path,new String(res.body(),StandardCharsets.UTF_8)).isEqualTo(expected);
        return res;
    }
    private Map<String,Object> json(String method,String path,String token,Long project,Object data,int expected) throws Exception {
        return Json.parseMap(new String(request(method,path,token,project,data,expected).body(),StandardCharsets.UTF_8));
    }
    private String login(String email) throws Exception {
        return json("POST","/api/v1/auth/login",null,null,Json.obj("email",email,"password",PASSWORD),200).get("access_token").toString();
    }
    private String waitStatus(long run, String... wanted) throws Exception {
        long end=System.nanoTime()+Duration.ofSeconds(360).toNanos();
        while(System.nanoTime()<end) {
            String status=jdbc.queryForObject("SELECT status FROM simulation_runs WHERE id=?",String.class,run);
            if(List.of(wanted).contains(status)) return status;
            if(List.of("FAILED","STOPPED","COMPLETED").contains(status)) throw new AssertionError("Unexpected terminal state: "+jdbc.queryForMap("SELECT status,error_message FROM simulation_runs WHERE id=?",run));
            Thread.sleep(500);
        }
        throw new AssertionError("Timed out waiting for run "+run);
    }
    @Test void realCarlaHttpRolesAndLifecycle() throws Exception {
        long adminId=user("admin@carla-demo.invalid","ADMIN");
        long engineerId=user("engineer@carla-demo.invalid","ENGINEER");
        long reviewerId=user("reviewer@carla-demo.invalid","REVIEWER");
        long managerId=user("manager@carla-demo.invalid","MANAGER");
        user("outsider@carla-demo.invalid","ENGINEER");
        user("experience@carla-demo.invalid","EXPERIENCER");
        byte[] oldImage={(byte) 0xff,(byte) 0xd8,(byte) 0xff,1};
        byte[] newImage={(byte) 0xff,(byte) 0xd8,(byte) 0xff,2};
        Path legacy=Path.of("target/carla-api-isolated-demo-third/avatars/"+engineerId);
        Files.createDirectories(legacy.getParent());
        Files.write(legacy,oldImage);
        jdbc.update("UPDATE users SET avatar_url=? WHERE id=?", "/api/v1/avatars/"+engineerId+"?v=legacy",engineerId);
        assertThat(avatars.read(engineerId).orElseThrow().bytes()).isEqualTo(oldImage);
        TransactionTemplate tx=new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(s -> { avatars.save("engineer@carla-demo.invalid",newImage); s.setRollbackOnly(); });
        assertThat(avatars.read(engineerId).orElseThrow().bytes()).isEqualTo(oldImage);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_avatars WHERE user_id=?",Integer.class,engineerId)).isZero();
        avatars.save("engineer@carla-demo.invalid",newImage);
        assertThat(avatars.read(engineerId).orElseThrow().bytes()).isEqualTo(newImage);
        tx.executeWithoutResult(s -> { avatars.remove("engineer@carla-demo.invalid"); s.setRollbackOnly(); });
        assertThat(avatars.read(engineerId).orElseThrow().bytes()).isEqualTo(newImage);
        avatars.remove("engineer@carla-demo.invalid");
        assertThat(avatars.read(engineerId)).isEmpty();
        assertThat(Files.readAllBytes(legacy)).isEqualTo(oldImage);
        long project=((Number)bootstrap.ensureDefaultProject(adminId).get("project_id")).longValue();
        long workspace=jdbc.queryForObject("SELECT workspace_id FROM projects WHERE id=?",Long.class,project);
        jdbc.update("UPDATE workspaces SET manager_id=? WHERE id=?",managerId,workspace);
        jdbc.update("INSERT INTO workspace_members(workspace_id,user_id) VALUES (?,?),(?,?)",workspace,engineerId,workspace,reviewerId);
        String admin=login("admin@carla-demo.invalid"), engineer=login("engineer@carla-demo.invalid"), reviewer=login("reviewer@carla-demo.invalid");
        String manager=login("manager@carla-demo.invalid"), outsider=login("outsider@carla-demo.invalid"), experience=login("experience@carla-demo.invalid");
        var status=json("GET",P+"/carla/status",engineer,project,null,200);
        assertThat(status).containsEntry("connected",true).containsEntry("compatible",true);
        request("GET",P+"/carla/runs",null,null,null,401);
        request("GET",P+"/carla/runs",manager,null,null,403);
        var definition=Json.obj("name","CARLA API isolated demo","ego_speeds_kmh",List.of(40),"trigger_distances_m",List.of(25),
            "pedestrian_speeds_mps",List.of(1.5),"stops_at_curb",List.of(false),"weathers",List.of("CLEAR"),"times_of_day",List.of("DAY"),"run_baseline",false);
        request("POST",P+"/families",reviewer,project,definition,403);
        long scenario=((Number)json("POST",P+"/families",engineer,project,definition,201).get("scenario_id")).longValue();
        request("POST",P+"/families/"+scenario+"/run",manager,null,Json.obj("with_aeb_off",false),403);
        request("POST",P+"/families/"+scenario+"/run",reviewer,project,Json.obj("with_aeb_off",false),403);
        request("POST",P+"/families/"+scenario+"/run",engineer,project,Json.obj("with_aeb_off",false),202);
        long run=jdbc.queryForObject("SELECT id FROM simulation_runs WHERE scenario_id=?",Long.class,scenario);
        waitStatus(run,"COMPLETED");
        assertThat(jdbc.queryForMap("SELECT simulator_type,simulator_version,status FROM simulation_runs WHERE id=?",run))
            .containsEntry("simulator_type","CARLA").containsEntry("simulator_version","carla-0.9.16-xosc16").containsEntry("status","COMPLETED");
        for(String token:List.of(admin,engineer,reviewer)) {
            var data=json("GET",P+"/runs/"+run+"/carla-data",token,project,null,200);
            assertThat(data).containsEntry("has_video",true);
            assertThat(request("GET",P+"/runs/"+run+"/carla-files/frames.csv",token,project,null,200).body().length).isGreaterThan(100);
            assertThat(request("GET",P+"/runs/"+run+"/carla-video",token,project,null,200).body().length).isGreaterThan(1000);
        }
        request("GET",P+"/runs/"+run+"/carla-data",manager,project,null,403);
        request("GET",P+"/runs/"+run+"/carla-data",outsider,project,null,404);
        request("GET",P+"/runs/"+run+"/carla-data",experience,project,null,403);
        long vehicle=jdbc.queryForObject("SELECT MIN(id) FROM carla_vehicle_models",Long.class);
        long personal=((Number)json("POST",P+"/projects",experience,null,Json.obj("name","Personal demo","carla_vehicle_model_id",vehicle),201).get("id")).longValue();
        var empty=Json.parseList(new String(request("GET",P+"/carla/runs",experience,personal,null,200).body(),StandardCharsets.UTF_8));
        assertThat(empty).isEmpty();
        request("GET",P+"/runs/"+run+"/carla-data",experience,personal,null,404);
        for(String token:List.of(admin,engineer,reviewer)) {
            var list=Json.parseList(new String(request("GET",P+"/carla/runs",token,project,null,200).body(),StandardCharsets.UTF_8));
            assertThat(list).anySatisfy(item -> assertThat(((Number)Json.asMap(item).get("id")).longValue()).isEqualTo(run));
        }
        var range=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+P+"/runs/"+run+"/carla-video"))
            .header("Authorization","Bearer "+engineer).header("X-VehicSim-Project",Long.toString(project)).header("Range","bytes=0-99").GET().build();
        var partial=http.send(range,HttpResponse.BodyHandlers.ofByteArray());
        assertThat(partial.statusCode()).isEqualTo(206);
        assertThat(partial.body()).hasSize(100);
        request("DELETE",P+"/runs/"+run,engineer,project,null,409);
        request("POST",P+"/runs/"+run+"/carla",reviewer,project,null,403);
        long retry=((Number)json("POST",P+"/runs/"+run+"/carla",engineer,project,null,202).get("run_id")).longValue();
        waitStatus(retry,"RUNNING");
        request("POST",P+"/runs/"+retry+"/cancel",engineer,project,null,202);
        waitStatus(retry,"STOPPED");
        request("DELETE",P+"/runs/"+retry,reviewer,project,null,403);
        request("DELETE",P+"/runs/"+retry,engineer,project,null,400); // A CARLA rerun is not a baseline.
        request("POST",P+"/families/"+scenario+"/run",engineer,project,Json.obj("with_aeb_off",false),202);
        long cancelled=jdbc.queryForObject("SELECT MAX(id) FROM simulation_runs WHERE scenario_id=? AND purpose='BASELINE'",Long.class,scenario);
        waitStatus(cancelled,"RUNNING");
        request("POST",P+"/runs/"+cancelled+"/cancel",engineer,project,null,202);
        waitStatus(cancelled,"STOPPED");
        request("DELETE",P+"/runs/"+cancelled,engineer,project,null,200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM projects WHERE id=?",Integer.class,personal)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM simulation_runs WHERE id=?",Integer.class,run)).isEqualTo(1);
        System.out.println("CARLA_API_DEMO_PASS: completed video, roles, isolated access, retry cancellation and deletion");
    }
}
