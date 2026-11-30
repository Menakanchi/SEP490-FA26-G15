package com.vsos.backend.service.common;

import com.vsos.backend.service.auth.OtpService;
import com.vsos.backend.config.AuthProperties;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

/** Mail OTP không được xếp hàng sau các lượt mô phỏng (simulationExecutor chỉ 1 luồng khi chạy CARLA). */
class MailServiceAsyncTest {

    @Test
    void otpMailRunsOnItsOwnExecutor() throws Exception {
        Async async = MailService.class.getMethod("sendOtp", String.class, String.class, OtpService.Purpose.class)
                .getAnnotation(Async.class);
        assertThat(async).isNotNull();
        assertThat(async.value()).isEqualTo("mailExecutor");
    }

    @Test
    void missingSmtpNeverLogsOtp() {
        var sender = mock(JavaMailSenderImpl.class);
        var service = new MailService(sender, mock(AuthProperties.class));
        Logger logger = (Logger) LoggerFactory.getLogger(MailService.class);
        ListAppender<ILoggingEvent> messages = new ListAppender<>();
        messages.start();
        logger.addAppender(messages);
        try {
            service.sendOtp("personal@example.com", "582961", OtpService.Purpose.ACTIVATE);
            assertThat(messages.list).extracting(ILoggingEvent::getFormattedMessage)
                    .anyMatch(message -> message.contains("SMTP chưa được cấu hình"))
                    .noneMatch(message -> message.contains("582961"));
        } finally {
            logger.detachAppender(messages);
            messages.stop();
        }
    }

    @Test
    void smtpErrorCannotEchoOtpIntoLogs() {
        var sender = mock(JavaMailSenderImpl.class);
        when(sender.getUsername()).thenReturn("sender@example.com");
        when(sender.getPassword()).thenReturn("configured");
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        doThrow(new IllegalStateException("provider echoed 582961")).when(sender).send(message);
        var service = new MailService(sender, mock(AuthProperties.class));
        Logger logger = (Logger) LoggerFactory.getLogger(MailService.class);
        ListAppender<ILoggingEvent> messages = new ListAppender<>();
        messages.start();
        logger.addAppender(messages);
        try {
            service.sendOtp("personal@example.com", "582961", OtpService.Purpose.ACTIVATE);
            assertThat(messages.list).extracting(ILoggingEvent::getFormattedMessage)
                    .anyMatch(value -> value.contains("Gửi email xác minh thất bại"))
                    .noneMatch(value -> value.contains("582961"));
        } finally {
            logger.detachAppender(messages);
            messages.stop();
        }
    }
}
