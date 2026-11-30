package com.vsos.backend.service.accountrequest;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.repository.accountrequest.AccountRequestRepository;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.common.AdminRepository;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.Item;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.RowError;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser.InvalidExcelException;
import com.vsos.backend.service.notification.NotificationService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Blob;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class AccountRequestService {
    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
    private final AccountRequestRepository repo;
    private final AccountRequestExcelParser parser;
    private final NotificationService notifications;
    private final AdminRepository admins;
    private final LegacyAwarePasswordEncoder passwords;
    private final CompanyEmailGenerator emails;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();
    public AccountRequestService(AccountRequestRepository repo, AccountRequestExcelParser parser, NotificationService notifications,
                                 AdminRepository admins, LegacyAwarePasswordEncoder passwords, CompanyEmailGenerator emails,
                                 ApplicationEventPublisher events) {
        this.repo = repo; this.parser = parser; this.notifications = notifications;
        this.admins = admins; this.passwords = passwords; this.emails = emails; this.events = events;
    }

    public List<Item> preview(String filename, byte[] content) {
        List<Item> items = parser.parse(filename, content);
        List<RowError> errors = new ArrayList<>();
        Set<String> unavailable = repo.unavailableEmails(items.stream().map(Item::personalEmail).toList());
        for (Item item : items) {
            if (unavailable.contains(item.personalEmail()))
                errors.add(new RowError(item.rowNumber(), "personal_email", "Email không thể sử dụng cho yêu cầu này"));
        }
        if (!errors.isEmpty()) throw new InvalidExcelException(errors);
        return items;
    }

    @Transactional
    public long create(long managerId, String title, String description, String filename, byte[] content) {
        String cleanTitle = required(title, "Tiêu đề", 255);
        String cleanDescription = required(description, "Mô tả", 10000);
        List<Item> items = preview(filename, content);
        String safeFilename = filename == null ? "" : filename.replace('\\', '/');
        safeFilename = safeFilename.substring(safeFilename.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (safeFilename.isBlank() || safeFilename.length() > 255) throw new InvalidRequestException("Tên file không hợp lệ");
        long id = repo.insertRequest(managerId, cleanTitle, cleanDescription, safeFilename, content);
        // Acquire unique email locks in a consistent order across concurrent requests.
        for (Item item : items.stream().sorted(Comparator.comparing(Item::personalEmail)).toList()) {
            try { repo.insertItem(id, item.rowNumber(), item.lastName(), item.middleName(), item.firstName(), item.personalEmail(), item.requestedRole()); }
            catch (DuplicateKeyException e) {
                throw new InvalidExcelException(List.of(new RowError(item.rowNumber(), "personal_email", "Email không thể sử dụng cho yêu cầu này")));
            }
        }
        for (Row admin : repo.activeAdmins()) {
            notifications.notify(admin.lng("id"), managerId, null, "SYSTEM", "Yêu cầu cấp tài khoản mới",
                    "Có yêu cầu cấp tài khoản mới cần xem xét: " + cleanTitle, "ACCOUNT_REQUEST", id);
        }
        AuditLog.event("account_request.create", "success", "request_id", id, "by", managerId);
        return id;
    }

    public Map<String, Object> list(Long ownerId, int page, int size, String search, String status) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE)
            throw new InvalidRequestException("Trang hoặc kích thước trang không hợp lệ");
        String q = search == null || search.isBlank() ? null : search.trim();
        if (q != null && q.length() > 255) throw new InvalidRequestException("Từ khóa tìm kiếm quá dài");
        String s = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (s != null && !STATUSES.contains(s)) throw new InvalidRequestException("Trạng thái không hợp lệ");
        return Map.of("items", repo.list(ownerId, s, q, size, page * size).stream().map(Row::asMap).toList(),
                "page", page, "size", size, "total", repo.count(ownerId, s, q));
    }

    public Map<String, Object> detail(Long ownerId, long id) {
        Row row = repo.find(id, ownerId);
        if (row == null) throw new NotFoundException("yêu cầu cấp tài khoản");
        Map<String, Object> result = new LinkedHashMap<>(row.asMap());
        List<Row> rows = repo.items(id);
        Set<String> planned = new HashSet<>();
        List<Map<String, Object>> items = new ArrayList<>();
        int created = 0, sent = 0, failed = 0, pending = 0;
        for (Row item : rows) {
            Map<String, Object> data = new LinkedHashMap<>(item.asMap());
            if (item.get("created_user_id") != null) created++;
            switch (Objects.toString(item.str("email_status"), "PENDING")) {
                case "SENT" -> sent++;
                case "FAILED" -> failed++;
                default -> pending++;
            }
            if (ownerId == null && "PENDING".equals(row.str("status"))) {
                String proposed = emails.allocate(item.str("first_name"), item.str("last_name"), item.str("middle_name"),
                        value -> planned.contains(value) || admins.emailOrPersonalEmailExists(value) || repo.pendingEmailExists(value));
                planned.add(proposed);
                data.put("generated_email", proposed);
            }
            items.add(data);
        }
        result.put("items", items);
        result.put("created_count", created);
        result.put("email_counts", Map.of("sent", sent, "failed", failed, "pending", pending));
        return result;
    }

    public record Attachment(String filename, byte[] content) {}
    public Attachment attachment(Long ownerId, long id) {
        Row row = repo.findAttachment(id, ownerId);
        if (row == null) throw new NotFoundException("yêu cầu cấp tài khoản");
        Object value = row.get("file_content");
        try {
            byte[] bytes = value instanceof byte[] b ? b : ((Blob) value).getBytes(1, (int) ((Blob) value).length());
            return new Attachment(row.str("file_name"), bytes);
        } catch (SQLException e) { throw new IllegalStateException("Không thể đọc file đính kèm", e); }
    }

    @Transactional
    public void reject(long adminId, long id, String reason) {
        String cleanReason = required(reason, "Lý do từ chối", 10000);
        Row row = repo.lock(id);
        if (row == null) throw new NotFoundException("yêu cầu cấp tài khoản");
        if (!"PENDING".equals(row.str("status"))) throw new InvalidRequestException("Yêu cầu đã được xử lý");
        repo.reject(id, adminId, cleanReason);
        notifications.notify(row.lng("requested_by_user_id"), adminId, null, "SYSTEM", "Yêu cầu cấp tài khoản bị từ chối",
                "Yêu cầu " + row.str("title") + " đã bị từ chối. Lý do: " + cleanReason, "ACCOUNT_REQUEST", id);
        AuditLog.event("account_request.reject", "success", "request_id", id, "by", adminId);
    }

    /** No email or credential leaves this transaction. Delivery is dispatched AFTER_COMMIT. */
    @Transactional
    public void approve(long adminId, long id) {
        Row request = repo.lock(id);
        if (request == null) throw new NotFoundException("yêu cầu cấp tài khoản");
        if (!"PENDING".equals(request.str("status"))) throw new InvalidRequestException("Yêu cầu đã được xử lý");
        admins.lockAccountCreation();
        Row manager = repo.lockManager(request.lng("requested_by_user_id"));
        if (manager == null || !manager.bool("is_active") || !"MANAGER".equals(manager.str("role")))
            throw new InvalidRequestException("Người gửi không còn là Manager đang hoạt động");
        List<Row> rows = repo.approvalItems(id);
        Attachment source = attachment(null, id);
        List<Item> original = parser.parse(source.filename(), source.content());
        if (rows.isEmpty() || rows.size() != original.size()) throw new InvalidRequestException("Dữ liệu yêu cầu không còn khớp file đã gửi");
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i); Item v = original.get(i);
            if (r.getInt("row_number") != v.rowNumber() || !Objects.equals(r.str("last_name"), v.lastName())
                    || !Objects.equals(r.str("middle_name"), v.middleName()) || !Objects.equals(r.str("first_name"), v.firstName())
                    || !Objects.equals(r.str("personal_email"), v.personalEmail()) || !Objects.equals(r.str("requested_role"), v.requestedRole())
                    || !Objects.equals(r.str("pending_personal_email"), v.personalEmail()) || r.get("created_user_id") != null)
                throw new InvalidRequestException("Dữ liệu yêu cầu không còn khớp file đã gửi");
            if (admins.emailOrPersonalEmailExists(v.personalEmail()))
                throw new InvalidRequestException("Email cá nhân không còn sử dụng được; hãy kiểm tra yêu cầu");
        }
        Set<String> planned = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            Row item = rows.get(i); Item v = original.get(i);
            String email = emails.allocate(v.firstName(), v.lastName(), v.middleName(),
                    value -> planned.contains(value) || admins.emailOrPersonalEmailExists(value) || repo.pendingEmailExists(value));
            planned.add(email);
            byte[] secret = new byte[32]; random.nextBytes(secret);
            String initialHash = passwords.encode(Base64.getUrlEncoder().withoutPadding().encodeToString(secret));
            java.util.Arrays.fill(secret, (byte) 0);
            long userId;
            try {
                userId = admins.createProvisionedUser(email, v.personalEmail(), v.lastName(), v.middleName(), v.firstName(), v.requestedRole(), initialHash);
            } catch (DuplicateKeyException ex) {
                throw new InvalidRequestException("Email không còn sử dụng được; hãy kiểm tra yêu cầu");
            }
            repo.linkUser(item.lng("id"), userId, email);
        }
        repo.approve(id, adminId);
        notifications.notify(request.lng("requested_by_user_id"), adminId, null, "SYSTEM", "Yêu cầu cấp tài khoản đã được duyệt",
                "Đã tạo " + rows.size() + " tài khoản cho yêu cầu " + request.str("title") + ".", "ACCOUNT_REQUEST", id);
        events.publishEvent(new AccountProvisionedEvent(id));
        AuditLog.event("account_request.approve", "success", "request_id", id, "by", adminId);
    }

    private static String required(String value, String label, int max) {
        if (value == null || value.isBlank()) throw new InvalidRequestException(label + " là bắt buộc");
        String text = value.trim();
        if (text.length() > max) throw new InvalidRequestException(label + " quá dài");
        return text;
    }
}
