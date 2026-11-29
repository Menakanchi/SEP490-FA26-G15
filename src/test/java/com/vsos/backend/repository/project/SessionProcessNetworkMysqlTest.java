package com.vsos.backend.repository.project;

import com.vsos.backend.common.Json;
import com.vsos.backend.service.auth.MfaService;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.net.ServerSocket;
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

/** Explicit opt-in: fresh loopback-only disposable DB and dedicated Redis network. */
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_PROCESS_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_session_process_demo[?].*")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_PROCESS_REDIS_PORT", matches = "[0-9]+")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_PROCESS_REDIS_CONTAINER", matches = "vsos-session-process-redis-[a-z0-9]+")
@EnabledIfEnvironmentVariable(named = "VSOS_SESSION_PROCESS_REDIS_NETWORK", matches = "vsos-session-process-network-[a-z0-9]+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=optional:file:./target/session-process-no-env.properties", "app.env=development", "server.address=127.0.0.1",
        "jwt.secret=404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970",
        "app.auth.mfa-encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "vehicsim.recover-on-startup=false", "vehicsim.data-root=./target/session-process-demo-data",
        "app.auth.login-attempts-per-ip=100", "spring.datasource.hikari.connection-timeout=3000",
        "spring.datasource.hikari.data-source-properties.connectTimeout=2000",
        "spring.datasource.hikari.data-source-properties.socketTimeout=3000",
        "spring.data.redis.timeout=2s", "spring.data.redis.connect-timeout=2s"
})
class SessionProcessNetworkMysqlTest {
    static final String PASSWORD = "Demo-only-2026!", USER = "mfa-session@example.invalid", OTHER = "other-session@example.invalid";
    static JdbcTemplate direct;
    static ProjectCleanupNetworkMysqlTest.WireProxy proxy;

    @DynamicPropertySource static void setup(DynamicPropertyRegistry properties) throws Exception {
        String url = System.getenv("VSOS_SESSION_PROCESS_URL");
        var data = new DriverManagerDataSource(url, "root", "vsos-demo-only");
        direct = new JdbcTemplate(data);
        assertThat(direct.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("vsos_session_process_demo");
        assertThat(direct.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class)).isZero();
        String schema = Files.readString(Path.of("database/mysql/01_schema.sql"), StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ", "CREATE DATABASE IF NOT EXISTS vsos_session_process_demo ")
                .replace("USE vehicsim;", "USE vsos_session_process_demo;");
        try (var connection = data.getConnection()) { ScriptUtils.executeSqlScript(connection, new ByteArrayResource(schema.getBytes(StandardCharsets.UTF_8))); }
        int end = url.indexOf('/', "jdbc:mysql://".length());
        proxy = new ProjectCleanupNetworkMysqlTest.WireProxy(Integer.parseInt(url.substring(url.lastIndexOf(':', end) + 1, end)));
        String viaProxy = url.substring(0, url.lastIndexOf(':', end) + 1) + proxy.port() + url.substring(end);
        properties.add("spring.datasource.url", () -> viaProxy);
        properties.add("spring.datasource.username", () -> "root");
        properties.add("spring.datasource.password", () -> "vsos-demo-only");
        properties.add("spring.data.redis.host", () -> "127.0.0.1");
        properties.add("spring.data.redis.port", () -> System.getenv("VSOS_SESSION_PROCESS_REDIS_PORT"));
    }

    @AfterAll static void closeProxy() throws Exception { if (proxy != null) proxy.close(); }
    @LocalServerPort int port;
    @Autowired PasswordEncoder encoder;
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Test void separateProcessesMfaCommitAndRedisOutage() throws Exception {
        for (String email : List.of(USER, OTHER)) direct.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,?,id,'Demo','User' FROM roles WHERE code='EXPERIENCER'", email, encoder.encode(PASSWORD));
        int port2; try (var socket = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) { port2 = socket.getLocalPort(); }
        Process second = startBackend(port2);
        try {
            awaitBackend(second, port2);
            assertThat(second.pid()).isNotEqualTo(ProcessHandle.current().pid());
            String initial = token(login(port, USER, null));
            String other = token(login(port2, OTHER, null));
            var setup = request(port, "POST", "/api/v1/auth/mfa/setup", initial, Map.of("password", PASSWORD));
            assertThat(setup.statusCode()).isEqualTo(200);
            String secret = Json.parseMap(setup.body()).get("secret").toString();
            String code = ReflectionTestUtils.invokeMethod(MfaService.class, "totp", decodeBase32(secret), System.currentTimeMillis() / 30_000);
            var enabled = request(port2, "POST", "/api/v1/auth/mfa/enable", initial, Map.of("password", PASSWORD, "code", code));
            assertThat(enabled.statusCode()).isEqualTo(200);
            var body = Json.parseMap(enabled.body());
            @SuppressWarnings("unchecked") List<String> recovery = (List<String>) body.get("recoveryCodes");
            String enabledToken = ((Map<?, ?>) body.get("session")).get("access_token").toString();
            assertThat(recovery).hasSize(10);
            long before = version();
            proxy.dropNextCommitRequest();
            assertThat(login(port, USER, recovery.get(0)).statusCode()).isBetween(500, 599);
            assertThat(proxy.lostCommit.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(version()).isEqualTo(before);
            assertThat(recoveryCount()).isEqualTo(10);
            assertThat(me(port2, enabledToken)).isEqualTo(200);

            proxy.dropNextCommitResponse();
            assertThat(login(port, USER, recovery.get(0)).statusCode()).isBetween(500, 599);
            assertThat(proxy.lostCommit.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(version()).isEqualTo(before + 1);
            assertThat(recoveryCount()).isEqualTo(9);
            assertThat(me(port2, enabledToken)).isEqualTo(401);
            assertThat(login(port2, USER, recovery.get(0)).statusCode()).isEqualTo(401);
            String retried = token(login(port2, USER, recovery.get(1)));
            assertThat(me(port, retried)).isEqualTo(200);

            var a = http.sendAsync(loginRequest(port, USER, recovery.get(2)), HttpResponse.BodyHandlers.ofString());
            var b = http.sendAsync(loginRequest(port2, USER, recovery.get(3)), HttpResponse.BodyHandlers.ofString());
            var results = List.of(a.get(), b.get());
            assertThat(results).allSatisfy(r -> assertThat(r.statusCode()).isEqualTo(200));
            var states = new java.util.ArrayList<Integer>();
            for (var r : results) states.add(me(port2, token(r)));
            assertThat(states).containsExactlyInAnyOrder(200, 401);
            String active = token(results.get(states.indexOf(200)));
            long versionBeforeOutage = version();
            int codesBeforeOutage = recoveryCount();
            try {
                docker("disconnect", "--force");
                assertThat(login(port2, USER, recovery.get(4)).statusCode()).isBetween(500, 599);
                assertThat(me(port, active)).isEqualTo(200);
                assertThat(version()).isEqualTo(versionBeforeOutage);
                assertThat(recoveryCount()).isEqualTo(codesBeforeOutage);
            } finally { docker("connect"); }
            String after = token(login(port2, USER, recovery.get(4)));
            assertThat(me(port, active)).isEqualTo(401);
            assertThat(me(port, after)).isEqualTo(200);
            assertThat(me(port2, other)).isEqualTo(200);
        } finally {
            second.destroy();
            if (!second.waitFor(15, TimeUnit.SECONDS)) { second.destroyForcibly(); assertThat(second.waitFor(15, TimeUnit.SECONDS)).isTrue(); }
        }
    }

    Process startBackend(int p) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String cp = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var builder = new ProcessBuilder(java, "-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"), "-cp", cp, "com.vsos.backend.VsosApplication", "--server.port=" + p, "--server.address=127.0.0.1",
                "--spring.config.import=optional:file:./target/session-process-no-env.properties", "--app.env=development",
                "--jwt.secret=404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970",
                "--app.auth.mfa-encryption-key=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
                "--spring.datasource.url=" + System.getenv("VSOS_SESSION_PROCESS_URL"), "--spring.datasource.username=root",
                "--spring.datasource.password=vsos-demo-only", "--spring.data.redis.host=127.0.0.1",
                "--spring.data.redis.port=" + System.getenv("VSOS_SESSION_PROCESS_REDIS_PORT"),
                "--spring.data.redis.timeout=2s", "--spring.data.redis.connect-timeout=2s",
                "--vehicsim.recover-on-startup=false", "--vehicsim.data-root=./target/session-process-demo-data",
                "--app.auth.login-attempts-per-ip=100").redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        var env = builder.environment(); String systemRoot = env.get("SystemRoot"); env.clear();
        if (systemRoot != null) env.put("SystemRoot", systemRoot);
        return builder.start();
    }
    void awaitBackend(Process process, int p) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (System.nanoTime() < deadline && process.isAlive()) {
            try { if (request(p, "GET", "/health", null, null).statusCode() == 200) return; } catch (java.io.IOException ignored) { }
            Thread.sleep(250);
        }
        throw new AssertionError("Demo backend did not start; alive=" + process.isAlive());
    }
    long version() { return direct.queryForObject("SELECT auth_version FROM users WHERE email=?", Long.class, USER); }
    int recoveryCount() { return direct.queryForObject("SELECT COUNT(*) FROM auth_mfa_recovery_codes WHERE user_id=(SELECT id FROM users WHERE email=?)", Integer.class, USER); }
    String token(HttpResponse<String> response) { assertThat(response.statusCode()).as(response.body()).isEqualTo(200); return Json.parseMap(response.body()).get("access_token").toString(); }
    HttpResponse<String> login(int p, String email, String code) throws Exception { return http.send(loginRequest(p, email, code), HttpResponse.BodyHandlers.ofString()); }
    HttpRequest loginRequest(int p, String email, String code) {
        var payload = new java.util.HashMap<String, String>(); payload.put("email", email); payload.put("password", PASSWORD); if (code != null) payload.put("mfa_code", code);
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + p + "/api/v1/auth/login")).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(payload))).build();
    }
    int me(int p, String token) throws Exception { return request(p, "GET", "/api/v1/auth/me", token, null).statusCode(); }
    HttpResponse<String> request(int p, String method, String path, String token, Object body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + p + path)).timeout(Duration.ofSeconds(20)).header("Content-Type", "application/json");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return http.send(builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(Json.write(body))).build(), HttpResponse.BodyHandlers.ofString());
    }
    static byte[] decodeBase32(String input) {
        var result = new java.io.ByteArrayOutputStream(); int buffer = 0, bits = 0;
        for (char c : input.toCharArray()) { buffer = (buffer << 5) | "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c); bits += 5; if (bits >= 8) { bits -= 8; result.write((buffer >> bits) & 255); } }
        return result.toByteArray();
    }
    static void docker(String command, String... options) throws Exception {
        var args = new java.util.ArrayList<>(List.of("docker", "network", command)); args.addAll(List.of(options));
        args.add(System.getenv("VSOS_SESSION_PROCESS_REDIS_NETWORK")); args.add(System.getenv("VSOS_SESSION_PROCESS_REDIS_CONTAINER"));
        var process = new ProcessBuilder(args).redirectErrorStream(true).start();
        assertThat(process.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8)).isZero();
    }
}
