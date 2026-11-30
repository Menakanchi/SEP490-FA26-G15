package com.vsos.backend.repository.accountrequest;

import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.springframework.stereotype.Repository;
import java.util.List;

/** Durable outbox using account-request items. All state transitions are transactional. */
@Repository
public class AccountDeliveryRepository {
    private final Db db;
    public AccountDeliveryRepository(Db db) { this.db = db; }

    public List<Row> due(Long requestId, int limit) {
        return db.list("SELECT i.id FROM account_request_items i JOIN account_requests r ON r.id=i.request_id "
                + "WHERE r.status='APPROVED' AND i.created_user_id IS NOT NULL AND i.email_status='PENDING' "
                + "AND (i.email_lease_until IS NULL OR i.email_lease_until<CURRENT_TIMESTAMP) "
                + "AND (? IS NULL OR i.request_id=?) ORDER BY i.id LIMIT ?", requestId, requestId, limit);
    }

    public boolean claim(long itemId, String token) {
        return db.update("UPDATE account_request_items i JOIN account_requests r ON r.id=i.request_id "
                + "SET i.email_lease_token=?, i.email_lease_until=DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 3 MINUTE), "
                + "i.email_attempts=i.email_attempts+1 WHERE i.id=? AND r.status='APPROVED' "
                + "AND i.created_user_id IS NOT NULL AND i.email_status='PENDING' "
                + "AND (i.email_lease_until IS NULL OR i.email_lease_until<CURRENT_TIMESTAMP)", token, itemId) == 1;
    }

    public Row lockedItem(long itemId, String token) {
        return db.first("SELECT i.id,i.request_id,i.created_user_id,i.personal_email,i.generated_email,i.requested_role,"
                + "i.last_name,i.middle_name,i.first_name,i.email_attempts FROM account_request_items i "
                + "WHERE i.id=? AND i.email_lease_token=? FOR UPDATE", itemId, token);
    }

    public Row lockedUser(long userId) {
        return db.first("SELECT id,email,personal_email,is_active,must_change_password FROM users WHERE id=? FOR UPDATE", userId);
    }

    public void rotate(long userId, String passwordHash) {
        db.update("UPDATE users SET password_hash=?,auth_version=COALESCE(auth_version,0)+1 WHERE id=?", passwordHash, userId);
    }

    public void finish(long itemId, String token, boolean success, String reason) {
        db.update("UPDATE account_request_items SET email_status=?,email_sent_at=CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE NULL END,"
                + "error_message=?,email_lease_token=NULL,email_lease_until=NULL WHERE id=? AND email_lease_token=? AND email_status='PENDING'",
                success ? "SENT" : "FAILED", success, reason, itemId, token);
    }

    public Row retryLock(long itemId) {
        return db.first("SELECT i.id,i.request_id,i.email_status,i.email_lease_until,r.status AS request_status "
                + "FROM account_request_items i JOIN account_requests r ON r.id=i.request_id WHERE i.id=? FOR UPDATE", itemId);
    }

    public boolean queueRetry(long itemId) {
        return db.update("UPDATE account_request_items SET email_status='PENDING',email_sent_at=NULL,error_message=NULL,"
                + "email_lease_token=NULL,email_lease_until=NULL WHERE id=? AND (email_lease_until IS NULL OR email_lease_until<CURRENT_TIMESTAMP)", itemId) == 1;
    }
}
