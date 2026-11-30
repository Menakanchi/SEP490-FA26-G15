package com.vsos.backend.service.workspace;

import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ChatMessage;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberCandidate;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberProfile;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberProject;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MemberTask;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.dto.workspace.WorkspaceDtos.RemoveMemberResult;
import com.vsos.backend.dto.workspace.WorkspaceDtos.UserRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.WorkspaceDetail;
import com.vsos.backend.dto.workspace.WorkspaceDtos.WorkspaceSummary;
import com.vsos.backend.repository.workspace.WorkspaceRepository;
import com.vsos.backend.repository.workspace.WorkspaceRepository.UserAccount;
import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.vsos.backend.service.notification.NotificationService;

/**
 * Manager quản lý workspace được Admin gán (ADR-038): thêm Engineer / Reviewer giữ role sẵn có; Admin duyệt yêu cầu cấp role.
 * ADMIN xem và thao tác được mọi workspace. Role MANAGER / ADMIN kiểm ở controller ({@code VehicSimAccess});
 * lớp này kiểm "đúng workspace của mình": workspace của Manager khác trả 404 như project khác, không lộ là có tồn tại.
 * <p>
 * Chưa làm (TD-30): app vẫn chạy trên một project, nên thêm / bớt thành viên chưa đổi dữ liệu mà người đó nhìn thấy.
 */
@Service
public class WorkspaceService {

    /** Role cấp được khi thêm vào workspace (ADR-035/045); Manager quản lý qua {@code workspaces.manager_id}, không là thành viên. */
    public static final Set<String> MEMBER_ROLES = Set.of("ENGINEER", "REVIEWER");
    /** Role của tài khoản tự đăng ký và role trả về khi rời workspace cuối cùng nếu được cấp theo luồng cũ. */
    public static final String SELF_SIGNUP_ROLE = "EXPERIENCER";
    private static final Map<String, String> ROLE_LABEL = Map.of("ENGINEER", "Kỹ sư", "REVIEWER", "Người duyệt");
    /** Độ dài email tối đa (RFC 5321); dài hơn chắc chắn không phải email. */
    static final int EMAIL_MAX = 254;
    /** Hình dạng email tối thiểu (có phần trước @, tên miền có dấu chấm); chuỗi khác không đem đi hỏi DB. */
    private static final java.util.regex.Pattern EMAIL_SHAPE = java.util.regex.Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    private final WorkspaceRepository repo;
    private final NotificationService notifications;
    private final WorkspaceChatHub chat;

    public WorkspaceService(WorkspaceRepository repo, NotificationService notifications, WorkspaceChatHub chat) {
        this.repo = repo;
        this.notifications = notifications;
        this.chat = chat;
    }

    /** M1: Manager thấy workspace mình quản lý; ADMIN thấy tất cả. */
    public List<WorkspaceSummary> listWorkspaces(long userId, String role) {
        return isAdmin(role) ? repo.listAll() : repo.listManagedBy(userId);
    }

    /** M2: thông tin workspace và các project bên trong. */
    public WorkspaceDetail detail(long userId, long workspaceId) {
        WorkspaceSummary ws = requireMemberOrManager(userId, workspaceId);
        return new WorkspaceDetail(ws, repo.projectsOf(workspaceId));
    }

    /** M3: mọi thành viên của workspace. */
    public List<MemberItem> members(long userId, long workspaceId) {
        requireMemberOrManager(userId, workspaceId);
        return repo.membersOf(workspaceId);
    }

    /**
     * Hồ sơ một thành viên (ADR-074). Chỉ Manager được gán của workspace hoặc ADMIN; thành viên khác và người ngoài nhận 404 như
     * mọi route workspace (không lộ workspace / người dùng). Người không ở workspace này cũng 404.
     */
    public MemberProfile memberProfile(long userId, String role, long workspaceId, long memberUserId) {
        requireAccessible(userId, role, workspaceId);
        Row u = repo.memberProfile(workspaceId, memberUserId);
        if (u == null) {
            throw new NotFoundException("thành viên");
        }
        List<MemberProject> projects = repo.memberProjects(workspaceId, memberUserId).stream()
                .map(p -> new MemberProject(p.lng("id"), p.str("name"), p.str("status"), p.bool("owner"))).toList();
        Map<String, Integer> taskCounts = new LinkedHashMap<>();
        for (String s : List.of("TODO", "IN_PROGRESS", "REVIEW", "DONE")) taskCounts.put(s, 0);
        repo.memberTaskCounts(workspaceId, memberUserId).forEach(r -> taskCounts.put(r.str("status"), (int) r.lng("n")));
        List<MemberTask> tasks = repo.memberRecentTasks(workspaceId, memberUserId, 10).stream()
                .map(t -> new MemberTask(t.lng("id"), t.str("title"), t.str("status"), t.str("priority"), (int) t.lng("progress_pct"),
                        toDate(t.get("due_date")), t.bool("overdue"))).toList();
        Map<String, Integer> reportCounts = new LinkedHashMap<>();
        for (String s : List.of("SUBMITTED", "APPROVED", "REJECTED")) reportCounts.put(s, 0);
        repo.memberReportCounts(workspaceId, memberUserId).forEach(r -> reportCounts.put(r.str("status"), (int) r.lng("n")));
        AuditLog.event("workspace.member_view", "success", "workspace_id", workspaceId, "user_id", memberUserId, "by", userId);
        return new MemberProfile(u.lng("user_id"), u.str("full_name"), u.str("email"), u.str("role"), u.bool("is_active"),
                u.str("phone_number"), u.str("gender"), u.str("bio"), u.str("avatar_url"), u.ts("last_login_at"),
                u.ts("account_created_at"), u.ts("joined_at"),
                u.isNull("added_by_id") ? null : new UserRef(u.lng("added_by_id"), u.str("added_by_name"), u.str("added_by_email")),
                projects, taskCounts, tasks, reportCounts);
    }

    private static LocalDate toDate(Object value) {
        if (value == null) return null;
        if (value instanceof LocalDate d) return d;
        return ((java.sql.Date) value).toLocalDate();
    }

    /**
     * M4 (bước chọn người): tìm tài khoản hợp lệ đang hoạt động, chưa ở workspace, theo EMAIL ĐÚNG HOÀN TOÀN. Để trống hoặc
     * không giống email thì trả danh sách rỗng (không bao giờ liệt kê người dùng), khớp một phần cũng không ra: nếu cho dò theo
     * tên hay một phần email thì Manager lấy được toàn bộ email người tự đăng ký.
     */
    public List<MemberCandidate> candidates(long userId, String role, long workspaceId, String q) {
        requireAccessible(userId, role, workspaceId);
        String email = q == null ? "" : q.trim();
        if (email.length() > EMAIL_MAX) {
            throw new InvalidRequestException("Email tối đa " + EMAIL_MAX + " ký tự");
        }
        if (!EMAIL_SHAPE.matcher(email).matches()) {
            return List.of();
        }
        return repo.candidateByEmail(workspaceId, email);
    }

    /**
     * M4: Admin cấp role cho Experiencer, hoặc thêm Engineer / Reviewer giữ role hiện có.
     */
    @Transactional
    public MemberItem addMember(long userId, String role, long workspaceId, long memberUserId, String grantedRole) {
        WorkspaceSummary ws = requireAccessible(userId, role, workspaceId);
        requireActiveForWrite(repo, ws);
        if (grantedRole == null || !MEMBER_ROLES.contains(grantedRole)) {
            throw new InvalidRequestException("Chọn vai trò ENGINEER hoặc REVIEWER cho người được thêm");
        }
        UserAccount account = repo.findUser(memberUserId);
        if (account == null) {
            throw new NotFoundException("người dùng");
        }
        if (!account.active()) {
            throw new InvalidRequestException("Tài khoản này đang bị khoá, không thêm vào workspace được");
        }
        if (repo.isMember(workspaceId, memberUserId)) {
            throw new InvalidRequestException("Người này đã là thành viên của workspace");
        }
        boolean promoted = SELF_SIGNUP_ROLE.equals(account.role());
        if (promoted && !isAdmin(role)) {
            throw new InvalidRequestException("Cần Admin duyệt yêu cầu cấp vai trò cho tài khoản Experiencer");
        }
        if (!promoted && !MEMBER_ROLES.contains(account.role())) {
            throw new InvalidRequestException("Không thể thêm tài khoản có vai trò " + account.role());
        }
        if (!promoted && !account.role().equals(grantedRole)) {
            throw new InvalidRequestException("Vai trò đã có của tài khoản là " + account.role() + "; không thể thay đổi khi thêm vào workspace");
        }
        String roleGrant = promoted ? null : repo.existingGrantedRole(memberUserId, account.role());
        if (promoted) repo.setRole(memberUserId, grantedRole);
        repo.addMember(workspaceId, memberUserId, userId, roleGrant);
        String label = ROLE_LABEL.get(grantedRole);
        notifications.notify(memberUserId, userId, workspaceId, "MEMBER_ADDED", "Bạn được thêm vào workspace " + ws.name(),
                "Quản lý " + ws.manager().fullName() + " đã thêm bạn vào workspace " + ws.name() + " với vai trò " + label
                        + (promoted ? ". Đăng nhập lại để thấy đủ chức năng của vai trò mới." : "."), "WORKSPACE", workspaceId);
        AuditLog.event("workspace.member_add", "success", "workspace_id", workspaceId, "user_id", memberUserId, "by", userId,
                "granted_role", grantedRole);
        return repo.membersOf(workspaceId).stream().filter(m -> m.userId() == memberUserId).findFirst()
                .orElseThrow(() -> new IllegalStateException("thành viên vừa thêm không đọc lại được"));
    }

    /**
     * M5: bớt một thành viên. Người đó tự rời mọi project của workspace (FK CASCADE) và task chưa xong của họ về "chưa giao".
     * Người đang làm chủ project trong workspace thì chưa bớt được — chưa có luồng chuyển chủ project, bớt đi sẽ để project mồ côi.
     * Role được cấp lúc thêm (ADR-045) trả về EXPERIENCER khi người đó không còn ở workspace nào và role chưa bị Admin đổi khác;
     * role có từ trước (Admin cấp) giữ nguyên.
     */
    @Transactional
    public RemoveMemberResult removeMember(long userId, String role, long workspaceId, long memberUserId) {
        WorkspaceSummary ws = requireAccessible(userId, role, workspaceId);
        requireActiveForWrite(repo, ws);
        if (!repo.isMember(workspaceId, memberUserId)) {
            throw new NotFoundException("thành viên");
        }
        // Đồng bộ với addMember và các lần bớt khác trước khi đọc / xoá nguồn gốc role.
        UserAccount account = repo.findUser(memberUserId);
        List<String> owned = repo.ownedProjectNames(workspaceId, memberUserId);
        if (!owned.isEmpty()) {
            throw new InvalidRequestException("Người này đang là chủ " + owned.size() + " project trong workspace ("
                    + String.join(", ", owned) + "); chưa bớt khỏi workspace được");
        }
        int projects = repo.projectMembershipCount(workspaceId, memberUserId);
        // Task đã DONE giữ người làm để còn lịch sử; task chưa xong về "chưa giao" để Manager giao lại.
        int tasks = repo.unassignOpenTasks(workspaceId, memberUserId);
        String granted = repo.grantedRole(workspaceId, memberUserId);
        repo.removeMember(workspaceId, memberUserId);
        chat.disconnect(workspaceId, memberUserId);
        boolean reverted = granted != null && repo.workspaceCount(memberUserId) == 0 && account != null && granted.equals(account.role());
        if (reverted) {
            repo.setRole(memberUserId, SELF_SIGNUP_ROLE);
        }
        // Bảng không có loại "rời workspace" riêng nên dùng SYSTEM.
        notifications.notify(memberUserId, userId, workspaceId, "SYSTEM", "Bạn không còn ở workspace " + ws.name(),
                "Bạn đã được bớt khỏi workspace " + ws.name() + "."
                        + (tasks > 0 ? " " + tasks + " task chưa xong của bạn đã chuyển về chưa giao." : "")
                        + (reverted ? " Tài khoản của bạn trở về loại tự đăng ký (Experiencer)." : ""),
                "WORKSPACE", workspaceId);
        AuditLog.event("workspace.member_remove", "success", "workspace_id", workspaceId, "user_id", memberUserId, "by", userId,
                "projects", projects, "unassigned_tasks", tasks, "role_reverted", reverted);
        return new RemoveMemberResult(memberUserId, projects, tasks, reverted);
    }

    /** Workspace mà người này được quản lý (Manager được gán hoặc ADMIN); không thì 404. Dùng chung với {@link WorkspaceTaskService}. */
    /** Workspace mà người này là Manager được gán hoặc thành viên; không thì 404 (không lộ workspace của người khác). */
    public WorkspaceSummary requireMemberOrManager(long userId, long workspaceId) {
        WorkspaceSummary ws = repo.find(workspaceId);
        if (ws == null || !(ws.manager().id() == userId || repo.isMember(workspaceId, userId))) {
            throw new NotFoundException("workspace");
        }
        return ws;
    }

    /** Người này có phải Manager được gán của workspace không. */
    public static boolean isManagerOf(WorkspaceSummary ws, long userId) {
        return ws.manager().id() == userId;
    }

    public WorkspaceSummary requireAccessible(long userId, String role, long workspaceId) {
        WorkspaceSummary ws = repo.find(workspaceId);
        if (ws == null || (!isAdmin(role) && ws.manager().id() != userId)) {
            throw new NotFoundException("workspace");
        }
        return ws;
    }

    static void requireActive(WorkspaceSummary ws) {
        if (ws == null || !"ACTIVE".equals(ws.status())) {
            throw new InvalidRequestException("Workspace đã lưu trữ, không thay đổi được");
        }
    }

    static void requireActiveForWrite(WorkspaceRepository repo, WorkspaceSummary ws) {
        requireActive(ws);
        // The locking read sees the latest committed status and serializes with archive.
        if (!repo.lockActiveWorkspace(ws.id())) {
            throw new InvalidRequestException("Workspace đã lưu trữ, không thay đổi được");
        }
    }

    void requireActiveForWrite(WorkspaceSummary ws) {
        requireActiveForWrite(repo, ws);
    }

    private static boolean isAdmin(String role) {
        return "ADMIN".equals(role);
    }
    /** Danh sách workspace người dùng tham gia (Manager: managed, Engineer/Reviewer: member). */
    public List<WorkspaceSummary> listMyWorkspaces(long userId, String role) {
        if ("MANAGER".equals(role)) {
            return repo.listManagedBy(userId);
        }
        return repo.listForMember(userId);
    }

    /**
     * Tin nhắn trao đổi trong workspace (FE-03): không mốc thì {@code limit} tin mới nhất; {@code afterId} chỉ tin gửi sau tin đó
     * (tải bù khi nối lại kênh realtime); {@code beforeId} tin ngay trước tin đó (xem tin cũ hơn). Chỉ Manager được gán hoặc
     * thành viên; người ngoài 404.
     */
    public List<ChatMessage> listMessages(long userId, long workspaceId, int limit, Long afterId, Long beforeId) {
        requireMemberOrManager(userId, workspaceId);
        if ((afterId != null && afterId < 0) || (beforeId != null && beforeId < 1)) {
            throw new InvalidRequestException("Mốc tin nhắn không hợp lệ");
        }
        if (afterId != null && beforeId != null) {
            throw new InvalidRequestException("Chỉ chọn một mốc: tin mới hơn (after) hoặc tin cũ hơn (before)");
        }
        return repo.listMessages(workspaceId, Math.min(Math.max(limit, 1), 200), afterId, beforeId);
    }

    /**
     * Manager được gán sửa tên và mô tả workspace còn ACTIVE (FE-03 Edit Workspace). Manager của workspace khác nhận 404 như
     * khi xem; đổi Manager hay lưu trữ vẫn là việc của Admin. Tên unique toàn hệ thống (migration 012).
     */
    @Transactional
    public WorkspaceSummary updateInfo(long userId, String role, long workspaceId, String name, String description) {
        WorkspaceSummary ws = requireAccessible(userId, role, workspaceId);
        requireActiveForWrite(repo, ws);
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty()) {
            throw new InvalidRequestException("Tên workspace không được để trống");
        }
        if (cleanName.length() > 150) {
            throw new InvalidRequestException("Tên workspace tối đa 150 ký tự");
        }
        String cleanDescription = description == null || description.isBlank() ? null : description.trim();
        if (cleanDescription != null && cleanDescription.length() > 10000) {
            throw new InvalidRequestException("Mô tả tối đa 10000 ký tự");
        }
        if (repo.nameTaken(cleanName, workspaceId)) {
            throw new InvalidRequestException("Tên workspace đã được sử dụng");
        }
        repo.updateInfo(workspaceId, cleanName, cleanDescription);
        AuditLog.event("workspace.update_info", "success", "workspace_id", workspaceId, "by", userId,
                "renamed", !cleanName.equals(ws.name()));
        return repo.find(workspaceId);
    }

    /** Gửi tin nhắn không kèm mã chống trùng (client cũ). */
    public ChatMessage sendMessage(long userId, long workspaceId, String messageText) {
        return sendMessage(userId, workspaceId, messageText, null);
    }

    /**
     * Gửi tin nhắn trao đổi trong workspace (FE-03). Có {@code clientMessageId}: gửi lại cùng mã và nội dung (sau khi mất phản hồi)
     * trả đúng tin đã lưu, không tạo tin mới và không đẩy lại realtime; cùng mã nhưng khác nội dung bị từ chối (TD-73).
     */
    @Transactional
    public ChatMessage sendMessage(long userId, long workspaceId, String messageText, String clientMessageId) {
        WorkspaceSummary ws = requireMemberOrManager(userId, workspaceId);
        requireActive(ws);
        // Khoá độc quyền: người gửi cùng workspace tuần tự để id tự tăng commit đúng thứ tự (xem lockActiveWorkspaceForMessage).
        if (!repo.lockActiveWorkspaceForMessage(ws.id())) {
            throw new InvalidRequestException("Workspace đã lưu trữ, không thay đổi được");
        }
        String text = messageText == null ? "" : messageText.trim();
        if (text.isEmpty()) {
            throw new InvalidRequestException("Nội dung tin nhắn không được để trống");
        }
        if (text.length() > 2000) {
            throw new InvalidRequestException("Nội dung tin nhắn tối đa 2000 ký tự");
        }
        String key = clientMessageId == null || clientMessageId.isBlank() ? null : clientMessageId;
        if (key != null) {
            ChatMessage earlier = repo.findMessageByClientId(workspaceId, userId, key);
            if (earlier != null) {
                if (!earlier.messageText().equals(text)) {
                    throw new InvalidRequestException("Mã tin nhắn này đã dùng cho nội dung khác");
                }
                return earlier;
            }
        }
        long id = repo.insertMessage(workspaceId, userId, text, key);
        ChatMessage sent = new ChatMessage(id, workspaceId,
                repo.membersOf(workspaceId).stream()
                        .filter(m -> m.userId() == userId)
                        .findFirst()
                        .map(m -> new UserRef(m.userId(), m.fullName(), m.email()))
                        .orElse(new UserRef(ws.manager().id(), ws.manager().fullName(), ws.manager().email())),
                text, java.time.LocalDateTime.now(), null);
        chat.publish(sent);
        return sent;
    }

    /** Dung lượng tối đa một file đính kèm chat (khớp {@code spring.servlet.multipart.max-file-size} và CHECK của bảng). */
    public static final int MAX_ATTACHMENT_BYTES = 5 * 1024 * 1024;

    /** Đuôi file được gửi trong chat và kiểu MIME backend gán (không tin kiểu client gửi). */
    static final java.util.Map<String, String> ATTACHMENT_TYPES = java.util.Map.ofEntries(
            java.util.Map.entry("png", "image/png"), java.util.Map.entry("jpg", "image/jpeg"), java.util.Map.entry("jpeg", "image/jpeg"),
            java.util.Map.entry("gif", "image/gif"), java.util.Map.entry("webp", "image/webp"),
            java.util.Map.entry("pdf", "application/pdf"), java.util.Map.entry("txt", "text/plain"), java.util.Map.entry("csv", "text/csv"),
            java.util.Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            java.util.Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            java.util.Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            java.util.Map.entry("zip", "application/zip"));

    /**
     * Gửi một file / ảnh kèm chú thích (có thể rỗng) vào chat workspace. Kiểm quyền và chống gửi trùng như tin chữ; file tối đa
     * {@link #MAX_ATTACHMENT_BYTES}, đuôi trong {@link #ATTACHMENT_TYPES}; ảnh phải đúng chữ ký định dạng để không giả ảnh.
     */
    @Transactional
    public ChatMessage sendAttachment(long userId, long workspaceId, String originalName, byte[] content, String caption, String clientMessageId) {
        WorkspaceSummary ws = requireMemberOrManager(userId, workspaceId);
        requireActive(ws);
        if (!repo.lockActiveWorkspaceForMessage(ws.id())) {
            throw new InvalidRequestException("Workspace đã lưu trữ, không thay đổi được");
        }
        String name = cleanFileName(originalName);
        String type = ATTACHMENT_TYPES.get(extension(name));
        if (type == null) {
            throw new InvalidRequestException("Chỉ gửi được ảnh (png, jpg, gif, webp) hoặc file pdf, txt, csv, docx, xlsx, pptx, zip");
        }
        if (content == null || content.length == 0) {
            throw new InvalidRequestException("File rỗng");
        }
        if (content.length > MAX_ATTACHMENT_BYTES) {
            throw new InvalidRequestException("File tối đa 5 MB");
        }
        if (type.startsWith("image/") && !looksLikeImage(type, content)) {
            throw new InvalidRequestException("Nội dung file không đúng định dạng ảnh");
        }
        String text = caption == null ? "" : caption.trim();
        if (text.length() > 2000) {
            throw new InvalidRequestException("Nội dung tin nhắn tối đa 2000 ký tự");
        }
        String key = clientMessageId == null || clientMessageId.isBlank() ? null : clientMessageId;
        if (key != null && !key.matches("^[A-Za-z0-9_-]{8,64}$")) {
            throw new InvalidRequestException("Mã tin nhắn gồm 8–64 ký tự chữ, số, gạch ngang hoặc gạch dưới");
        }
        if (key != null) {
            ChatMessage earlier = repo.findMessageByClientId(workspaceId, userId, key);
            if (earlier != null) {
                if (earlier.attachment() == null || !earlier.messageText().equals(text) || earlier.attachment().sizeBytes() != content.length) {
                    throw new InvalidRequestException("Mã tin nhắn này đã dùng cho nội dung khác");
                }
                return earlier;
            }
        }
        long id = repo.insertMessage(workspaceId, userId, text, key);
        long attachmentId = repo.insertAttachment(id, workspaceId, name, type, content);
        ChatMessage sent = new ChatMessage(id, workspaceId, senderRef(ws, userId), text, java.time.LocalDateTime.now(), null,
                new com.vsos.backend.dto.workspace.WorkspaceDtos.ChatAttachment(attachmentId, name, type, content.length, type.startsWith("image/")));
        chat.publish(sent);
        AuditLog.event("workspace.chat_attachment", "success", "workspace_id", workspaceId, "by", userId, "bytes", content.length);
        return sent;
    }

    /** "File & ảnh đã gửi" của workspace (mới nhất trước). */
    public List<com.vsos.backend.dto.workspace.WorkspaceDtos.ChatAttachmentItem> listAttachments(long userId, long workspaceId, int limit) {
        requireMemberOrManager(userId, workspaceId);
        return repo.listAttachments(workspaceId, Math.min(Math.max(limit, 1), 200));
    }

    /** Nội dung một file đính kèm; người ngoài workspace hoặc file của workspace khác nhận 404. */
    public com.vsos.backend.repository.common.Row attachmentContent(long userId, long workspaceId, long attachmentId) {
        requireMemberOrManager(userId, workspaceId);
        com.vsos.backend.repository.common.Row row = repo.attachmentContent(workspaceId, attachmentId);
        if (row == null) throw new NotFoundException("file đính kèm");
        return row;
    }

    private UserRef senderRef(WorkspaceSummary ws, long userId) {
        return repo.membersOf(ws.id()).stream()
                .filter(m -> m.userId() == userId)
                .findFirst()
                .map(m -> new UserRef(m.userId(), m.fullName(), m.email()))
                .orElse(new UserRef(ws.manager().id(), ws.manager().fullName(), ws.manager().email()));
    }

    static String cleanFileName(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|:*?]", "_").strip();
        if (name.isEmpty()) name = "file";
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /** Chữ ký đầu file của các định dạng ảnh cho phép. */
    static boolean looksLikeImage(String type, byte[] b) {
        return switch (type) {
            case "image/png" -> b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/jpeg" -> b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
            case "image/gif" -> b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8';
            case "image/webp" -> b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

    /**
     * Mở kênh chat realtime (SSE) của workspace cho Manager được gán hoặc thành viên; người ngoài 404 như khi đọc tin.
     * Kênh tự đóng sau một thời gian để client nối lại và được kiểm quyền lần nữa ({@link WorkspaceChatHub}).
     */
    public SseEmitter openChatStream(long userId, long workspaceId) {
        requireMemberOrManager(userId, workspaceId);
        return chat.subscribe(workspaceId, userId);
    }
}
