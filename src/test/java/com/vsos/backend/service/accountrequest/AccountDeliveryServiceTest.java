package com.vsos.backend.service.accountrequest;

import com.vsos.backend.repository.accountrequest.AccountDeliveryRepository;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.service.common.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import com.vsos.backend.config.VehicSimConfig;

import java.util.Map;
import java.util.function.Consumer;
import org.springframework.transaction.TransactionStatus;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AccountDeliveryServiceTest {
    private final AccountDeliveryRepository repo = mock(AccountDeliveryRepository.class);
    private final MailService mail = mock(MailService.class);
    private final LegacyAwarePasswordEncoder passwords = mock(LegacyAwarePasswordEncoder.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private AccountDeliveryService service;

    @SuppressWarnings("unchecked")
    @BeforeEach void setup() {
        when(tx.execute(any())).thenAnswer(a -> ((TransactionCallback<Object>) a.getArgument(0)).doInTransaction(null));
        doAnswer(a -> { ((Consumer<TransactionStatus>) a.getArgument(0)).accept(null); return null; })
                .when(tx).executeWithoutResult(any());
        service = new AccountDeliveryService(repo, mail, passwords, tx, events, "production", "123456789");
        when(repo.claim(eq(7L), anyString())).thenReturn(true);
        when(repo.lockedItem(eq(7L), anyString())).thenReturn(new Row(Map.of(
                "created_user_id", 12L, "personal_email", "personal@example.com", "generated_email", "annv@vehicsim.com",
                "requested_role", "ENGINEER", "last_name", "Nguyễn", "middle_name", "Văn", "first_name", "An", "email_attempts", 1)));
        when(repo.lockedUser(12L)).thenReturn(user(true));
        when(mail.isConfigured()).thenReturn(true);
        when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
    }

    private Row user(boolean pending) {
        return new Row(Map.of("id", 12L, "is_active", true, "must_change_password", pending,
                "email", "annv@vehicsim.com", "personal_email", "personal@example.com"));
    }

    @Test void provisioningDoesNotShareOtpMailExecutor() throws Exception {
        Async annotation = AccountDeliveryService.class.getMethod("afterProvisioned", AccountProvisionedEvent.class).getAnnotation(Async.class);
        assertNotNull(annotation);
        assertEquals("accountDeliveryExecutor", annotation.value());
    }

    @Test void fullDeliveryExecutorDiscardsWakeupForDurableRecovery() {
        ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) new VehicSimConfig().accountDeliveryExecutor();
        executor.initialize();
        try {
            assertEquals(64, executor.getQueueCapacity());
            assertInstanceOf(java.util.concurrent.ThreadPoolExecutor.DiscardPolicy.class,
                    executor.getThreadPoolExecutor().getRejectedExecutionHandler());
        } finally {
            executor.shutdown();
        }
    }

    @Test void disabledWorkerNeverDispatchesOnEventOrSchedule() {
        ReflectionTestUtils.setField(service, "workerEnabled", false);
        service.afterProvisioned(new AccountProvisionedEvent(42L));
        service.recoverPending();
        verify(repo, never()).due(any(), anyInt());
        verifyNoInteractions(mail);
    }

    @Test void demoPasswordOnlyOnFirstClaimAndNeverOnRetry() {
        service = new AccountDeliveryService(repo, mail, passwords, tx, events, "development", "123456789");
        service.sendOne(7L);
        verify(passwords).encode("123456789");
        reset(passwords);
        when(passwords.encode(anyString())).thenReturn("bcrypt-hash");
        when(repo.lockedItem(eq(7L), anyString())).thenReturn(new Row(Map.of(
                "created_user_id", 12L, "personal_email", "personal@example.com", "generated_email", "annv@vehicsim.com",
                "requested_role", "ENGINEER", "last_name", "Nguyễn", "middle_name", "Văn", "first_name", "An", "email_attempts", 2)));
        service.sendOne(7L);
        ArgumentCaptor<String> next = ArgumentCaptor.forClass(String.class);
        verify(passwords).encode(next.capture());
        assertNotEquals("123456789", next.getValue());
    }

    @Test void successRotatesBeforeSendingAndMarksAcceptedWithLease() {
        service.sendOne(7L);
        ArgumentCaptor<String> secret = ArgumentCaptor.forClass(String.class);
        verify(passwords).encode(secret.capture());
        assertNotEquals("123456789", secret.getValue());
        assertTrue(secret.getValue().length() >= 24);
        var inOrder = inOrder(repo, mail);
        inOrder.verify(repo).rotate(12L, "bcrypt-hash");
        inOrder.verify(mail).sendAccountProvisioning("personal@example.com", "Nguyễn Văn An", "annv@vehicsim.com", "ENGINEER", secret.getValue());
        inOrder.verify(repo).finish(eq(7L), anyString(), eq(true), isNull());
    }

    @Test void smtpFailureIsNotMarkedSent() {
        doThrow(new IllegalStateException("provider failure")).when(mail)
                .sendAccountProvisioning(anyString(), anyString(), anyString(), anyString(), anyString());
        service.sendOne(7L);
        verify(repo).finish(eq(7L), anyString(), eq(false), contains("thử lại"));
    }

    @Test void unavailableSmtpDoesNotRotateCredential() {
        when(mail.isConfigured()).thenReturn(false);
        service.sendOne(7L);
        verify(repo, never()).rotate(anyLong(), anyString());
        verify(mail, never()).sendAccountProvisioning(anyString(), anyString(), anyString(), anyString(), any());
        verify(repo).finish(eq(7L), anyString(), eq(false), contains("SMTP"));
    }

    @Test void activatedAccountIsNotResetOnResend() {
        when(repo.lockedUser(12L)).thenReturn(user(false));
        service.sendOne(7L);
        verify(repo, never()).rotate(anyLong(), anyString());
        verify(mail).sendAccountProvisioning(anyString(), anyString(), anyString(), anyString(), isNull());
    }

    @Test void competingWorkerCannotSendWithoutLease() {
        when(repo.claim(eq(7L), anyString())).thenReturn(false);
        service.sendOne(7L);
        verify(mail, never()).sendAccountProvisioning(anyString(), anyString(), anyString(), anyString(), any());
        verify(repo, never()).finish(anyLong(), anyString(), anyBoolean(), any());
    }

    @Test void mismatchedEmailCannotReceiveCredentials() {
        when(repo.lockedUser(12L)).thenReturn(new Row(Map.of("id", 12L, "is_active", true,
                "must_change_password", true, "email", "other@vehicsim.com", "personal_email", "personal@example.com")));
        service.sendOne(7L);
        verify(repo, never()).rotate(anyLong(), anyString());
        verify(repo).finish(eq(7L), anyString(), eq(false), contains("không còn hợp lệ"));
    }

    @Test void approvedRetryQueuesAndPublishesEventWithoutSendingInline() {
        when(repo.retryLock(7L)).thenReturn(new Row(Map.of("request_id", 42L, "request_status", "APPROVED")));
        when(repo.queueRetry(7L)).thenReturn(true);
        service.retry(7L);
        verify(events).publishEvent(new AccountProvisionedEvent(42L));
        verify(mail, never()).sendAccountProvisioning(anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test void retryRejectsUnapprovedAndLeasedItems() {
        when(repo.retryLock(7L)).thenReturn(new Row(Map.of("request_id", 42L, "request_status", "PENDING")));
        assertThrows(RuntimeException.class, () -> service.retry(7L));
        verify(repo, never()).queueRetry(7L);
        when(repo.retryLock(7L)).thenReturn(new Row(Map.of("request_id", 42L, "request_status", "APPROVED")));
        when(repo.queueRetry(7L)).thenReturn(false);
        assertThrows(RuntimeException.class, () -> service.retry(7L));
        verifyNoInteractions(events);
    }
}
