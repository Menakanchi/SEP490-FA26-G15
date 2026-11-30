package com.vsos.backend.repository.accountrequest;

import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

@Repository
public class AccountRequestRepository {
    private final Db db;
    public AccountRequestRepository(Db db) { this.db = db; }

    /** Return the requested values, not stored addresses, preserving the database's email collation. */
    public Set<String> unavailableEmails(List<String> emails) {
        if (emails.isEmpty()) return Set.of();
        String candidates = emails.stream().map(ignored -> "SELECT ? AS email").collect(Collectors.joining(" UNION ALL "));
        String prefix = "SELECT candidate.email FROM (" + candidates + ") candidate WHERE EXISTS (";
        Object[] params = emails.toArray();
        Set<String> unavailable = new LinkedHashSet<>();
        db.list(prefix + "SELECT 1 FROM users u WHERE u.email=candidate.email OR u.personal_email=candidate.email)", params)
                .forEach(row -> unavailable.add(row.str("email")));
        db.list(prefix + "SELECT 1 FROM account_request_items i WHERE i.pending_personal_email=candidate.email)", params)
                .forEach(row -> unavailable.add(row.str("email")));
        return unavailable;
    }
    public long insertRequest(long managerId, String title, String description, String filename, byte[] content) {
        return db.insert("INSERT INTO account_requests(title,description,requested_by_user_id,file_name,file_content,status) VALUES (?,?,?,?,?,'PENDING')",
                title, description, managerId, filename, content);
    }
    public void insertItem(long requestId, int rowNumber, String lastName, String middleName, String firstName,
                           String personalEmail, String requestedRole) {
        db.update("INSERT INTO account_request_items(request_id,`row_number`,last_name,middle_name,first_name,personal_email,requested_role,pending_personal_email,email_status) VALUES (?,?,?,?,?,?,?,?, 'PENDING')",
                requestId, rowNumber, lastName, middleName, firstName, personalEmail, requestedRole, personalEmail);
    }
    public List<Row> activeAdmins() {
        return db.list("SELECT u.id FROM users u JOIN roles r ON r.id=u.role_id WHERE r.code='ADMIN' AND u.is_active=TRUE");
    }
    public Row find(long id, Long ownerId) {
        return db.first("SELECT id,title,description,requested_by_user_id,file_name,status,decided_by_user_id,rejection_reason,created_date,decided_at FROM account_requests WHERE id=? AND (? IS NULL OR requested_by_user_id=?)", id, ownerId, ownerId);
    }
    public Row findAttachment(long id, Long ownerId) {
        return db.first("SELECT file_name,file_content FROM account_requests WHERE id=? AND (? IS NULL OR requested_by_user_id=?)", id, ownerId, ownerId);
    }
    public List<Row> items(long id) {
        return db.list("SELECT id,`row_number`,last_name,middle_name,first_name,personal_email,requested_role,generated_email,created_user_id,email_status,email_sent_at,error_message FROM account_request_items WHERE request_id=? ORDER BY `row_number`", id);
    }
    public List<Row> list(Long ownerId, String status, String search, int limit, int offset) {
        return db.list("SELECT id,title,description,requested_by_user_id,file_name,status,decided_by_user_id,rejection_reason,created_date,decided_at FROM account_requests WHERE (? IS NULL OR requested_by_user_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR LOCATE(?, title)>0 OR LOCATE(?, COALESCE(description,''))>0) ORDER BY created_date DESC,id DESC LIMIT ? OFFSET ?",
                ownerId, ownerId, status, status, search, search, search, limit, offset);
    }
    public long count(Long ownerId, String status, String search) {
        return ((Number) db.scalar("SELECT COUNT(*) FROM account_requests WHERE (? IS NULL OR requested_by_user_id=?) AND (? IS NULL OR status=?) AND (? IS NULL OR LOCATE(?, title)>0 OR LOCATE(?, COALESCE(description,''))>0)",
                ownerId, ownerId, status, status, search, search, search)).longValue();
    }
    public Row lock(long id) { return db.first("SELECT id,status,requested_by_user_id,title FROM account_requests WHERE id=? FOR UPDATE", id); }
    public Row lockManager(long id) {
        return db.first("SELECT u.id,u.is_active,r.code AS role FROM users u JOIN roles r ON r.id=u.role_id WHERE u.id=? FOR UPDATE", id);
    }
    public List<Row> approvalItems(long id) {
        return db.list("SELECT id,`row_number`,last_name,middle_name,first_name,personal_email,pending_personal_email,requested_role,created_user_id FROM account_request_items WHERE request_id=? ORDER BY `row_number` FOR UPDATE", id);
    }
    public boolean pendingEmailExists(String email) {
        return db.first("SELECT id FROM account_request_items WHERE pending_personal_email=? LIMIT 1 FOR UPDATE", email) != null;
    }
    public void linkUser(long itemId, long userId, String email) {
        if (db.update("UPDATE account_request_items SET created_user_id=?,generated_email=?,pending_personal_email=NULL WHERE id=? AND created_user_id IS NULL", userId, email, itemId) != 1)
            throw new IllegalStateException("Account request item changed during approval");
    }
    public void approve(long id, long adminId) {
        if (db.update("UPDATE account_requests SET status='APPROVED',decided_by_user_id=?,decided_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'", adminId, id) != 1)
            throw new IllegalStateException("Account request changed during approval");
    }
    public void reject(long id, long adminId, String reason) {
        db.update("UPDATE account_requests SET status='REJECTED',decided_by_user_id=?,rejection_reason=?,decided_at=CURRENT_TIMESTAMP WHERE id=?", adminId, reason, id);
        db.update("UPDATE account_request_items SET pending_personal_email=NULL WHERE request_id=?", id);
    }
}
