package com.vsos.backend.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.concurrent.ThreadLocalRandom;
import static org.assertj.core.api.Assertions.assertThat;

/** Synthetic examples only; rates are not representative of real users. */
@EnabledIfEnvironmentVariable(named = "VSOS_DLP_REDIS_PORT", matches = "[0-9]+")
class ExportAlertRedisTest {
    @Test void distinctExportsTriggerOnceWhileRepeatedAndOtherProjectsDoNot() throws Exception {
        var connection = new LettuceConnectionFactory(new RedisStandaloneConfiguration("127.0.0.1", Integer.parseInt(System.getenv("VSOS_DLP_REDIS_PORT"))));
        connection.afterPropertiesSet(); connection.start();
        var redis = new StringRedisTemplate(connection); redis.afterPropertiesSet();
        long user = ThreadLocalRandom.current().nextLong(1_000_000_000_000L, 8_000_000_000_000L);
        String key = "dlp:export:{" + user + ":";
        var logger = (Logger) LoggerFactory.getLogger("audit");
        var events = new ListAppender<ILoggingEvent>(); events.start(); logger.addAppender(events);
        try {
            var service = new ExportAlertService(redis, true, 4, 60);
            for (int i = 0; i < 30; i++) service.observe(user, 10L, "analysis_report", "1", 200);
            service.observe(user, 10L, "analysis_report_download", "1", 200);
            service.observe(user, 10L, "video", "99", 200);
            service.observe(user, 10L, "run_bundle", "2", 404);
            service.observe(user, 11L, "run_bundle", "3", 200);
            service.observe(user, 10L, "run_bundle", "2", 200);
            service.observe(user, 10L, "run_bundle", "3", 200);
            assertThat(events.list).isEmpty();
            service.observe(user, 10L, "run_bundle", "4", 200);
            service.observe(user, 10L, "run_bundle", "5", 200);
            assertThat(events.list).hasSize(1);
            assertThat(events.list.getFirst().getFormattedMessage()).contains("event=data.export_alert", "outcome=review", "project_id=10");
            assertThat(redis.getExpire(key + "10}")).isBetween(1L, 60L);
            events.list.clear();
            try (var executor = java.util.concurrent.Executors.newFixedThreadPool(8)) {
                var tasks = java.util.stream.IntStream.range(0, 12).<java.util.concurrent.Callable<Void>>mapToObj(i -> () -> {
                    service.observe(user, 12L, "run_bundle", Integer.toString(i), 200); return null;
                }).toList();
                for (var result : executor.invokeAll(tasks)) result.get();
            }
            assertThat(events.list).hasSize(1);
            assertThat(redis.opsForZSet().size(key + "12}")).isEqualTo(4L);
        } finally {
            redis.delete(java.util.List.of(key + "10}", key + "10}:alert", key + "11}", key + "11}:alert", key + "12}", key + "12}:alert"));
            logger.detachAppender(events); events.stop(); connection.destroy();
        }
    }
}
