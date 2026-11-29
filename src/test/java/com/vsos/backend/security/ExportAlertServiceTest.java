package com.vsos.backend.security;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

class ExportAlertServiceTest {
    @Test void onlySuccessfulProjectExportsAreCountedAndStorageFailureDoesNotBreakExport() {
        var redis = mock(StringRedisTemplate.class);
        var service = new ExportAlertService(redis, true, 4, 60);
        service.observe(1, 2L, "video", "42", 200);
        service.observe(1, 2L, "run_bundle", "42", 404);
        service.observe(1, null, "run_bundle", "42", 200);
        service.observe(1, 2L, "failures_csv", null, 200);
        verifyNoInteractions(redis);
        when(redis.execute(any(org.springframework.data.redis.core.script.RedisScript.class), anyList(), any(), any(), any()))
                .thenThrow(new IllegalStateException("secret-url-must-not-appear"));
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(ExportAlertService.class);
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start(); logger.addAppender(events);
        try {
            assertThatCode(() -> service.observe(1, 2L, "run_bundle", "42", 200)).doesNotThrowAnyException();
            assertThat(events.list).hasSize(1);
            assertThat(events.list.getFirst().getFormattedMessage()).doesNotContain("secret-url-must-not-appear");
        } finally { logger.detachAppender(events); events.stop(); }
    }
    @Test void disabledSignalDoesNotUseRedis() {
        var redis = mock(StringRedisTemplate.class);
        new ExportAlertService(redis, false, 4, 60).observe(1, 2L, "run_bundle", "42", 200);
        verifyNoInteractions(redis);
    }
    @Test void invalidLimitsAreRejectedWhenEnabled() {
        var redis = mock(StringRedisTemplate.class);
        assertThatThrownBy(() -> new ExportAlertService(redis, true, 1, 60).validate()).isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> new ExportAlertService(redis, false, 1, 60).validate()).doesNotThrowAnyException();
    }
}
