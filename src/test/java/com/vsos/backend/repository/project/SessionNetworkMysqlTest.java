package com.vsos.backend.repository.project;

import com.vsos.backend.VsosApplication;
import com.vsos.backend.common.Json;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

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

/** Only runs against a newly created disposable schema, Redis and Docker network. */
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_DEMO_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_session_demo[?].*")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_REDIS_PORT", matches = "[0-9]+")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_CONTAINER", matches = "vsos-session-mysql-[a-z0-9]+")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_NETWORK", matches = "vsos-session-network-[a-z0-9]+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=optional:file:./target/session-no-env.properties",
        "vehicsim.recover-on-startup=false", "vehicsim.data-root=./target/session-demo-data",
        "app.auth.login-attempts-per-ip=100", "spring.datasource.hikari.connection-timeout=3000",
        "spring.datasource.hikari.data-source-properties.connectTimeout=2000",
        "spring.datasource.hikari.data-source-properties.socketTimeout=3000"
})
class SessionNetworkMysqlTest {
    static ProjectCleanupNetworkMysqlTest.WireProxy proxy;
    static JdbcTemplate direct;

    @DynamicPropertySource static void setup(DynamicPropertyRegistry properties) throws Exception {
        String url = System.getenv("VSOS_SESSION_DEMO_URL");
        var data = new DriverManagerDataSource(url, "root", "vsos-demo-only");
        direct = new JdbcTemplate(data);
        assertThat(direct.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("vsos_session_demo");
        assertThat(direct.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class)).isZero();
        String schema = Files.readString(Path.of("database/mysql/01_schema.sql"), StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ", "CREATE DATABASE IF NOT EXISTS vsos_session_demo ")
                .replace("USE vehicsim;", "USE vsos_session_demo;");
        try (var connection = data.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8)));
        }
        int end = url.indexOf('/', "jdbc:mysql://".length());
        int port = Integer.parseInt(url.substring(url.lastIndexOf(':', end) + 1, end));
        proxy = new ProjectCleanupNetworkMysqlTest.WireProxy(port);
        String proxyUrl = url.substring(0, url.lastIndexOf(':', end) + 1) + proxy.port() + url.substring(end);
        properties.add("spring.datasource.url", () -> proxyUrl);
        properties.add("spring.datasource.username", () -> "root");
        properties.add("spring.datasource.password", () -> "vsos-demo-only");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> System.getenv("VSOS_SESSION_REDIS_PORT"));
    }

    @AfterAll static void closeProxy() throws Exception { if (proxy != null) proxy.close(); }
    @LocalServerPort int port;
    @Autowired PasswordEncoder encoder;
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    static final String PASSWORD = "Demo-only-2026!";
    static final String USER = "session-a@example.invalid";
    static final String OTHER = "session-b@example.invalid";

    @Test void commitOutcomesDisconnectAndTwoBackends() throws Exception {
        for (String email : List.of(USER, OTHER)) direct.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,?,id,'Demo','User' FROM roles WHERE code='EXPERIENCER'", email, encoder.encode(PASSWORD));
        var audit = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("audit");
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start(); audit.addAppender(events);
        try (var second = new SpringApplicationBuilder(VsosApplication.class).run(
                "--server.port=0", "--spring.config.import=optional:file:./target/session-no-env.properties",
                "--spring.datasource.url=" + System.getenv("VSOS_SESSION_DEMO_URL"),
                "--spring.datasource.username=root", "--spring.datasource.password=vsos-demo-only",
                "--spring.data.redis.host=127.0.0.1", "--spring.data.redis.port=" + System.getenv("VSOS_SESSION_REDIS_PORT"),
                "--vehicsim.recover-on-startup=false", "--vehicsim.data-root=./target/session-demo-data",
                "--app.auth.login-attempts-per-ip=100", "--spring.datasource.hikari.connection-timeout=3000",
                "--spring.datasource.hikari.data-source-properties.connectTimeout=2000",
                "--spring.datasource.hikari.data-source-properties.socketTimeout=3000")) {
            int port2 = ((ServletWebServerApplicationContext) second).getWebServer().getPort();
            String initial = login(port, USER), other = login(port2, OTHER);
            long version = version();
            events.list.clear();
            proxy.dropNextCommitRequest();
            assertThat(loginResponse(port, USER).statusCode()).isNotEqualTo(200);
            assertThat(proxy.lostCommit.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(events.list).extracting(e -> e.getFormattedMessage()).anyMatch(s -> s.contains("event=auth.login outcome=unconfirmed")).noneMatch(s -> s.contains("event=auth.login outcome=success"));
            assertThat(version()).isEqualTo(version);
            assertThat(me(port2, initial)).isEqualTo(200);

            events.list.clear();
            proxy.dropNextCommitResponse();
            assertThat(loginResponse(port, USER).statusCode()).isNotEqualTo(200);
            assertThat(proxy.lostCommit.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(events.list).extracting(e -> e.getFormattedMessage()).anyMatch(s -> s.contains("event=auth.login outcome=unconfirmed")).noneMatch(s -> s.contains("event=auth.login outcome=success"));
            assertThat(version()).isEqualTo(version + 1);
            assertThat(me(port2, initial)).isEqualTo(401);
            String retried = login(port2, USER);
            assertThat(me(port, retried)).isEqualTo(200);
            assertThat(me(port, other)).isEqualTo(200);

            var a = http.sendAsync(loginRequest(port, USER), HttpResponse.BodyHandlers.ofString());
            var b = http.sendAsync(loginRequest(port2, USER), HttpResponse.BodyHandlers.ofString());
            var responses = List.of(a.get(), b.get());
            assertThat(responses).allSatisfy(r -> assertThat(r.statusCode()).isEqualTo(200));
            var statuses = new java.util.ArrayList<Integer>();
            for (var response : responses) statuses.add(me(port2, Json.parseMap(response.body()).get("access_token").toString()));
            assertThat(statuses).containsExactlyInAnyOrder(200, 401);
            String active = Json.parseMap(responses.get(statuses.indexOf(200)).body()).get("access_token").toString();
            long beforeDisconnect = version();
            try {
                docker("disconnect", "--force");
                assertThat(me(port, active)).isEqualTo(503);
                assertThat(loginResponse(port2, USER).statusCode()).isNotEqualTo(200);
            } finally { docker("connect"); }
            assertThat(version()).isEqualTo(beforeDisconnect);
            assertThat(me(port2, active)).isEqualTo(200);
            assertThat(me(port2, other)).isEqualTo(200);
            String reconnected = login(port, USER);
            assertThat(me(port2, active)).isEqualTo(401);
            assertThat(me(port2, reconnected)).isEqualTo(200);
            assertThat(me(port, other)).isEqualTo(200);
        } finally { audit.detachAppender(events); events.stop(); }
    }

    long version() { return direct.queryForObject("SELECT auth_version FROM users WHERE email=?", Long.class, USER); }
    String login(int p, String email) throws Exception { var r = loginResponse(p, email); assertThat(r.statusCode()).as(r.body()).isEqualTo(200); return Json.parseMap(r.body()).get("access_token").toString(); }
    HttpResponse<String> loginResponse(int p, String email) throws Exception { return http.send(loginRequest(p, email), HttpResponse.BodyHandlers.ofString()); }
    HttpRequest loginRequest(int p, String email) { return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + p + "/api/v1/auth/login")).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(Map.of("email", email, "password", PASSWORD)))).build(); }
    int me(int p, String token) throws Exception { return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + p + "/api/v1/auth/me")).timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode(); }
    static void docker(String command, String... options) throws Exception {
        var args = new java.util.ArrayList<>(List.of("docker", "network", command));
        args.addAll(List.of(options)); args.add(System.getenv("VSOS_SESSION_NETWORK")); args.add(System.getenv("VSOS_SESSION_CONTAINER"));
        var process = new ProcessBuilder(args).redirectErrorStream(true).start();
        assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).isZero();
    }
}
