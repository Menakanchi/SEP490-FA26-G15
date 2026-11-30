package com.vsos.backend.service.accountrequest;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.repository.accountrequest.AccountDeliveryRepository;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.service.common.MailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** DB-backed delivery; no temporary password is persisted or exposed by any endpoint. */
@Service
@EnableScheduling
@Slf4j
public class AccountDeliveryService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final AccountDeliveryRepository repo;
    private final MailService mail;
    private final LegacyAwarePasswordEncoder passwords;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final String appEnv;
    private final String demoPassword;
    @Value("${app.account-provisioning.worker-enabled:true}")
    private boolean workerEnabled = true;
    private final AtomicBoolean databaseWarning = new AtomicBoolean();

    public AccountDeliveryService(AccountDeliveryRepository repo, MailService mail, LegacyAwarePasswordEncoder passwords,
            TransactionTemplate tx, ApplicationEventPublisher events,
            @Value("${app.env:development}") String appEnv,
            @Value("${app.account-provisioning.demo-password:}") String demoPassword) {
        this.repo = repo; this.mail = mail; this.passwords = passwords;
        // Do not join an AFTER_COMMIT listener's completed transaction, including when called synchronously in tests.
        if (tx.getTransactionManager() != null) {
            this.tx = new TransactionTemplate(tx.getTransactionManager());
            this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        } else {
            this.tx = tx; // mock TransactionTemplate in unit tests
        }
        this.events = events; this.appEnv = appEnv; this.demoPassword = demoPassword;
    }

    /** Admin-only controller must check authorization. Safe to call again after a FAILED or SENT attempt. */
    public void retry(long itemId) {
        tx.executeWithoutResult(status -> {
            Row item = repo.retryLock(itemId);
            if (item == null) throw new NotFoundException("dòng yêu cầu cấp tài khoản");
            if (!"APPROVED".equals(item.str("request_status")))
                throw new InvalidRequestException("Yêu cầu chưa được phê duyệt");
            if (!repo.queueRetry(itemId)) throw new InvalidRequestException("Email đang được xử lý");
            events.publishEvent(new AccountProvisionedEvent(item.lng("request_id")));
        });
    }

    @Async("accountDeliveryExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void afterProvisioned(AccountProvisionedEvent event) {
        if (workerEnabled) dispatch(event.requestId());
    }

    /** Recovers PENDING rows after process termination or an expired lease. FAILED needs an admin retry. */
    @Scheduled(fixedDelayString = "${app.account-provisioning.poll-delay-ms:15000}")
    public void recoverPending() {
        if (!workerEnabled) return;
        try {
            dispatch(null);
            if (databaseWarning.getAndSet(false)) log.info("Hàng đợi email cấp tài khoản đã hoạt động trở lại");
        } catch (DataAccessException e) {
            // Installation without migration 036 or a temporary DB outage must not emit a stack trace every poll.
            if (databaseWarning.compareAndSet(false, true))
                log.warn("Chưa đọc được hàng đợi email cấp tài khoản; kiểm tra kết nối DB và migration 035/036");
        }
    }

    void dispatch(Long requestId) {
        for (Row row : repo.due(requestId, 20)) sendOne(row.lng("id"));
    }

    void sendOne(long itemId) {
        String token = UUID.randomUUID().toString();
        Delivery delivery = tx.execute(status -> {
            if (!repo.claim(itemId, token)) return null;
            Row item = repo.lockedItem(itemId, token);
            if (item == null) return null;
            Row user = repo.lockedUser(item.lng("created_user_id"));
            if (user == null || !user.bool("is_active") || !same(user.str("email"), item.str("generated_email"))
                    || !same(user.str("personal_email"), item.str("personal_email"))) {
                repo.finish(itemId, token, false, "Tài khoản hoặc email không còn hợp lệ");
                return null;
            }
            if (!mail.isConfigured()) {
                repo.finish(itemId, token, false, "SMTP chưa được cấu hình");
                return null;
            }
            String temporaryPassword = null;
            if (user.bool("must_change_password")) {
                temporaryPassword = temporaryPassword(Integer.valueOf(1).equals(item.getInt("email_attempts")));
                repo.rotate(user.lng("id"), passwords.encode(temporaryPassword));
            }
            String name = (item.str("last_name") + " " + (item.str("middle_name") == null ? "" : item.str("middle_name") + " ")
                    + item.str("first_name")).trim();
            return new Delivery(item.str("personal_email"), name, item.str("generated_email"), item.str("requested_role"), temporaryPassword);
        });
        if (delivery == null) return;
        boolean sent = false;
        try {
            // The password rotation and lease are committed before SMTP is contacted.
            mail.sendAccountProvisioning(delivery.to, delivery.name, delivery.login, delivery.role, delivery.password);
            sent = true;
        } catch (RuntimeException ignored) {
            // SMTP outcome may be ambiguous after a timeout; do not persist provider error or secrets.
        }
        boolean accepted = sent;
        tx.executeWithoutResult(status -> repo.finish(itemId, token, accepted,
                accepted ? null : "Không gửi được email; Admin có thể thử lại"));
    }

    private String temporaryPassword(boolean firstAttempt) {
        if (firstAttempt && !"production".equalsIgnoreCase(appEnv) && !"prod".equalsIgnoreCase(appEnv)
                && "123456789".equals(demoPassword)) return demoPassword;
        byte[] bytes = new byte[24]; RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean same(String a, String b) { return a != null && b != null && a.equalsIgnoreCase(b); }

    /** Deliberately no generated toString: password is held only for the immediate SMTP call. */
    private static final class Delivery {
        final String to, name, login, role, password;
        Delivery(String to, String name, String login, String role, String password) {
            this.to = to; this.name = name; this.login = login; this.role = role; this.password = password;
        }
    }
}
