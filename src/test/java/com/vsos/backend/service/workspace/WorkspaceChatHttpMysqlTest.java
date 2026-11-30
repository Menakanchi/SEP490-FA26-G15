package com.vsos.backend.service.workspace;

import com.vsos.backend.common.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in: a fresh, disposable MySQL schema and dedicated Redis are mandatory. */
@EnabledIfEnvironmentVariable(named = "VSOS_CHAT_DEMO_URL", matches = "jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/vsos_chat_demo[?].*")
@EnabledIfEnvironmentVariable(named = "VSOS_CHAT_REDIS_PORT", matches = "[0-9]+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.config.import=optional:file:./target/chat-no-env.properties", "vehicsim.recover-on-startup=false",
        "vehicsim.video-storage.bucket=", "app.env=development", "app.auth.login-attempts-per-ip=100",
        "app.cors.allowed-origins=http://127.0.0.1:3198" })
class WorkspaceChatHttpMysqlTest {
    private static final Path ROOT = createRoot();
    private static Path createRoot() {
        try { return Files.createTempDirectory("vsos-chat-demo-"); }
        catch (Exception e) { throw new ExceptionInInitializerError(e); }
    }
    @AfterAll static void cleanup() throws Exception { FileSystemUtils.deleteRecursively(ROOT); }
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) throws Exception {
        String url = System.getenv("VSOS_CHAT_DEMO_URL");
        var ds = new DriverManagerDataSource(url, "root", "chat-demo-only");
        var db = new JdbcTemplate(ds);
        assertThat(db.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("vsos_chat_demo");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class)).isZero();
        String ddl = Files.readString(Path.of("database/mysql/01_schema.sql"), StandardCharsets.UTF_8)
                .replace("CREATE DATABASE IF NOT EXISTS vehicsim ", "CREATE DATABASE IF NOT EXISTS vsos_chat_demo ")
                .replace("USE vehicsim;", "USE vsos_chat_demo;");
        try (var c = ds.getConnection()) { ScriptUtils.executeSqlScript(c, new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8))); }
        p.add("spring.datasource.url", () -> url); p.add("spring.datasource.username", () -> "root");
        p.add("spring.datasource.password", () -> "chat-demo-only"); p.add("spring.data.redis.host", () -> "127.0.0.1");
        p.add("spring.data.redis.port", () -> System.getenv("VSOS_CHAT_REDIS_PORT"));
        p.add("vehicsim.data-root", ROOT::toString);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired WorkspaceChatHub chat;
    final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    static final String PASSWORD = "Chat-demo-only-2026!";

    long user(String email, String role) {
        db.update("INSERT INTO users(email,password_hash,role_id,last_name,first_name) SELECT ?,?,id,'Demo','Chat' FROM roles WHERE code=?", email, encoder.encode(PASSWORD), role);
        return db.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
    }
    HttpRequest.Builder request(String path, String token) {
        var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return b;
    }
    String login(String email) throws Exception {
        var r = client.send(request("/api/v1/auth/login", null).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(Map.of("email", email, "password", PASSWORD)))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        return Json.parseMap(r.body()).get("access_token").toString();
    }
    String event(BufferedReader reader) throws Exception {
        return CompletableFuture.supplyAsync(() -> {
            try {
                // Skip comment-only frames (heartbeat, ":probe" when the stream limit is hit); EventSource ignores them too.
                for (;;) {
                    StringBuilder result = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) result.append(line).append('\n');
                    String frame = result.toString();
                    if (line == null || frame.lines().anyMatch(l -> !l.startsWith(":"))) return frame;
                }
            } catch (Exception e) { throw new RuntimeException(e); }
        }).get(10, TimeUnit.SECONDS);
    }

    @Test void firstMessageAndConcurrentTabStreamsRespectWorkspaceAndLimits() throws Exception {
        long manager = user("chat-manager@example.invalid", "MANAGER"), engineer = user("chat-engineer@example.invalid", "ENGINEER");
        List<Long> workspaces = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            String name = "Chat demo " + i;
            db.update("INSERT INTO workspaces(name,manager_id,created_by_user_id) VALUES (?,?,?)", name, manager, manager);
            long id = db.queryForObject("SELECT id FROM workspaces WHERE name=?", Long.class, name);
            db.update("INSERT INTO workspace_members(workspace_id,user_id,added_by_user_id) VALUES (?,?,?)", id, engineer, manager);
            workspaces.add(id);
        }
        String readerToken = login("chat-engineer@example.invalid"), senderToken = login("chat-manager@example.invalid");
        String base = "/api/v1/vehicsim/workspaces/" + workspaces.get(0) + "/messages";
        var empty = client.send(request(base + "?limit=1", readerToken).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(empty.statusCode()).isEqualTo(200); assertThat(empty.body()).isEqualTo("[]");
        List<InputStream> streams = new ArrayList<>();
        try {
            List<BufferedReader> readers = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                var response = client.send(request(base + "/stream", readerToken).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
                assertThat(response.statusCode()).isEqualTo(200);
                streams.add(response.body()); readers.add(new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8)));
                assertThat(event(readers.get(i))).contains("event:ready");
            }
            var limited = client.send(request(base + "/stream", readerToken).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(limited.statusCode()).isEqualTo(429);
            var sent = client.send(request(base, senderToken).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.write(Map.of("message", "First demo message")))).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(sent.statusCode()).isEqualTo(201);
            for (var reader : readers) assertThat(event(reader)).contains("event:message", "First demo message");
            var after = client.send(request(base + "?limit=200&after=0", readerToken).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(after.statusCode()).isEqualTo(200); assertThat(after.body()).contains("First demo message");
            // TD-73: gửi lại cùng mã chống trùng (mất phản hồi) trả tin đã lưu, DB chỉ có một dòng; cùng mã khác nội dung bị từ chối.
            String resend = Json.write(Map.of("message", "Resend demo", "client_message_id", "demo-client-0001"));
            var first = client.send(request(base, senderToken).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(resend)).build(), HttpResponse.BodyHandlers.ofString());
            var second = client.send(request(base, senderToken).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(resend)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(first.statusCode()).isEqualTo(201); assertThat(second.statusCode()).isEqualTo(201);
            assertThat(Json.parseMap(second.body()).get("id")).isEqualTo(Json.parseMap(first.body()).get("id"));
            assertThat(db.queryForObject("SELECT COUNT(*) FROM workspace_messages WHERE message_text='Resend demo'", Integer.class)).isEqualTo(1);
            var clash = client.send(request(base, senderToken).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(Json.write(Map.of("message", "Other text", "client_message_id", "demo-client-0001")))).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(clash.statusCode()).isEqualTo(400);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM workspace_messages WHERE workspace_id<>?", Integer.class, workspaces.get(0))).isZero();
        } finally {
            chat.disconnect(workspaces.get(0), engineer);
            for (var stream : streams) stream.close();
        }
        if ("http://127.0.0.1:3198".equals(System.getenv("VSOS_CHAT_BROWSER_URL"))) {
            var process = new ProcessBuilder("node", "tests/workspace-chat-live-mysql.mjs")
                    .directory(Path.of("frontend").toFile()).redirectErrorStream(true);
            process.environment().put("VSOS_CHAT_BROWSER_URL", System.getenv("VSOS_CHAT_BROWSER_URL"));
            process.environment().put("VSOS_CHAT_BROWSER_BACKEND", "http://127.0.0.1:" + port);
            process.environment().put("VSOS_CHAT_BROWSER_READER", readerToken);
            process.environment().put("VSOS_CHAT_BROWSER_SENDER", senderToken);
            process.environment().put("VSOS_CHAT_BROWSER_WORKSPACE", workspaces.get(1).toString());
            Process browser = process.start();
            var output = CompletableFuture.supplyAsync(() -> {
                try { return new String(browser.getInputStream().readAllBytes(), StandardCharsets.UTF_8); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            try {
                assertThat(browser.waitFor(90, TimeUnit.SECONDS)).as("browser demo timeout").isTrue();
                assertThat(browser.exitValue()).as("browser demo: %s", output.get(5, TimeUnit.SECONDS)).isZero();
            } finally {
                if (browser.isAlive()) browser.destroyForcibly();
                chat.disconnectUser(engineer);
            }
        }
    }
}
