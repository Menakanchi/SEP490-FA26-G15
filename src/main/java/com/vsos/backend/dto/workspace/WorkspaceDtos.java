package com.vsos.backend.dto.workspace;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Body và kết quả của các route quản lý workspace (Manager — M1…M9): xem workspace mình quản lý, thành viên, thêm / bớt
 * thành viên (cấp role ENGINEER / REVIEWER khi thêm), giao và theo dõi task, duyệt báo cáo công việc. JSON snake_case giữ cùng quy ước với {@code frontend/src/services/vehicsim.ts}.
 */
public final class WorkspaceDtos {

    private WorkspaceDtos() {
    }

    /**
     * {@code PUT /workspaces/{id}}: Manager được gán sửa tên và mô tả workspace. Đổi Manager hoặc trạng thái vẫn ở Quản trị
     * ({@code /admin/workspaces}); độ dài khớp cột {@code workspaces.name} (150) và giới hạn mô tả của màn Admin.
     */
    public record UpdateWorkspaceRequest(
            @NotBlank(message = "Tên workspace không được để trống") @Size(max = 150, message = "Tên workspace tối đa 150 ký tự") String name,
            @Size(max = 10000, message = "Mô tả tối đa 10000 ký tự") String description) {
    }

    /** Thêm Experiencer và cấp role, hoặc giữ role Engineer / Reviewer hiện có. */
    public record AddMemberRequest(
            @JsonProperty("user_id") @NotNull Long userId,
            @NotBlank(message = "Chọn vai trò ENGINEER hoặc REVIEWER cho người được thêm") String role) {
    }

    /** Người dùng rút gọn: Manager của workspace, người đã thêm thành viên, chủ project. */
    public record UserRef(long id, @JsonProperty("full_name") String fullName, String email) {
    }

    /** Một dòng ở danh sách workspace (M1). */
    public record WorkspaceSummary(
            long id,
            String name,
            String description,
            String status,
            UserRef manager,
            @JsonProperty("member_count") int memberCount,
            @JsonProperty("project_count") int projectCount,
            @JsonProperty("pending_report_count") int pendingReportCount,
            @JsonProperty("created_date") LocalDateTime createdDate) {
    }

    public record ReportAttachment(@JsonProperty("file_name") String fileName,
                                   @JsonProperty("size_bytes") long sizeBytes) { }

    /** Project trong workspace (M2): Manager chỉ xem, không tạo — Engineer tự tạo project (ADR-037). */
    public record ProjectItem(
            long id,
            String name,
            String status,
            UserRef owner,
            @JsonProperty("member_count") int memberCount,
            @JsonProperty("created_date") LocalDateTime createdDate) {
    }

    /** Chi tiết một workspace (M2). */
    public record WorkspaceDetail(WorkspaceSummary workspace, List<ProjectItem> projects) {
    }

    /** Một thành viên (M3). {@code owned_project_count} &gt; 0 thì chưa bớt khỏi workspace được (M5). */
    public record MemberItem(
            @JsonProperty("user_id") long userId,
            @JsonProperty("full_name") String fullName,
            String email,
            String role,
            @JsonProperty("is_active") boolean isActive,
            @JsonProperty("joined_at") LocalDateTime joinedAt,
            @JsonProperty("added_by") UserRef addedBy,
            @JsonProperty("project_count") int projectCount,
            @JsonProperty("owned_project_count") int ownedProjectCount,
            @JsonProperty("open_task_count") int openTaskCount) {
    }

    /**
     * Hồ sơ một thành viên cho Manager của workspace (ADR-074): liên hệ, hoạt động và công việc trong workspace này.
     * Không có ngày sinh / địa chỉ (không cần cho quản lý nhóm). {@code task_counts} theo trạng thái task, {@code report_counts}
     * theo trạng thái báo cáo; {@code recent_tasks} tối đa 10 task mới cập nhật nhất.
     */
    public record MemberProfile(
            @JsonProperty("user_id") long userId,
            @JsonProperty("full_name") String fullName,
            String email,
            String role,
            @JsonProperty("is_active") boolean isActive,
            @JsonProperty("phone_number") String phoneNumber,
            String gender,
            String bio,
            @JsonProperty("avatar_url") String avatarUrl,
            @JsonProperty("last_login_at") LocalDateTime lastLoginAt,
            @JsonProperty("account_created_at") LocalDateTime accountCreatedAt,
            @JsonProperty("joined_at") LocalDateTime joinedAt,
            @JsonProperty("added_by") UserRef addedBy,
            List<MemberProject> projects,
            @JsonProperty("task_counts") Map<String, Integer> taskCounts,
            @JsonProperty("recent_tasks") List<MemberTask> recentTasks,
            @JsonProperty("report_counts") Map<String, Integer> reportCounts) {
    }

    /** Project trong workspace mà thành viên tham gia; {@code owner} = người tạo project. */
    public record MemberProject(long id, String name, String status, boolean owner) {
    }

    /** Task giao cho thành viên trong workspace. */
    public record MemberTask(long id, String title, String status, String priority,
                             @JsonProperty("progress_pct") int progressPct,
                             @JsonProperty("due_date") LocalDate dueDate,
                             boolean overdue) {
    }

    /** Người có thể thêm vào workspace (M4): Experiencer, Engineer hoặc Reviewer đang hoạt động, chưa là thành viên. */
    public record MemberCandidate(
            @JsonProperty("user_id") long userId,
            @JsonProperty("full_name") String fullName,
            String email,
            String role) {
    }

    /**
     * Kết quả bớt thành viên (M5): số project người đó bị rời theo (CASCADE {@code project_members}), số task chưa xong được gỡ người
     * nhận (task đã DONE giữ tên người làm để còn lịch sử) và người đó có bị trả role về EXPERIENCER không (ADR-045).
     */
    public record RemoveMemberResult(
            @JsonProperty("user_id") long userId,
            @JsonProperty("removed_project_memberships") int removedProjectMemberships,
            @JsonProperty("unassigned_tasks") int unassignedTasks,
            @JsonProperty("role_reverted") boolean roleReverted) {
    }

    /**
     * {@code POST /workspaces/{id}/tasks} và {@code PUT …/tasks/{taskId}} (M6, M7): gửi đủ mọi trường, trường để trống = không có
     * (không giao ai, không gắn project, không có hạn). {@code status} / {@code progress_pct} bỏ trống khi tạo = TODO / 0.
     */
    public record TaskRequest(
            @NotBlank(message = "Tên task không được để trống") @Size(max = 255, message = "Tên task tối đa 255 ký tự") String title,
            @Size(max = 5000, message = "Mô tả tối đa 5000 ký tự") String description,
            String priority,
            String status,
            @JsonProperty("progress_pct") @Min(value = 0, message = "Tiến độ từ 0 đến 100")
            @Max(value = 100, message = "Tiến độ từ 0 đến 100") Integer progressPct,
            @JsonProperty("assignee_id") Long assigneeId,
            @JsonProperty("project_id") Long projectId,
            @JsonProperty("due_date") LocalDate dueDate) {
    }

    /** Project rút gọn gắn với task. */
    public record ProjectRef(long id, String name) {
    }

    /**
     * Một task (M6, M7). {@code overdue}: quá hạn mà chưa DONE. {@code report_count} &gt; 0 thì không xoá / đổi project được.
     * {@code started_at}: ngày bắt đầu = lúc người phụ trách hiện tại được giao; null khi chưa có người phụ trách (ADR-084).
     */
    public record TaskItem(
            long id,
            String title,
            String description,
            String priority,
            String status,
            @JsonProperty("progress_pct") int progressPct,
            UserRef assignee,
            ProjectRef project,
            @JsonProperty("created_by") UserRef createdBy,
            @JsonProperty("due_date") LocalDate dueDate,
            boolean overdue,
            @JsonProperty("report_count") int reportCount,
            @JsonProperty("created_date") LocalDateTime createdDate,
            @JsonProperty("updated_at") LocalDateTime updatedAt,
            @JsonProperty("started_at") LocalDateTime startedAt) {
    }

    /** Task rút gọn gắn với báo cáo. */
    public record TaskRef(long id, String title) {
    }

    /** Một báo cáo công việc theo project (M8). {@code SUBMITTED} = chờ Manager duyệt; đã duyệt thì có người duyệt, lúc duyệt, nhận xét. */
    public record ReportItem(
            long id,
            ProjectRef project,
            TaskRef task,
            @JsonProperty("submitted_by") UserRef submittedBy,
            String title,
            String content,
            @JsonProperty("attachment_url") String attachmentUrl,
            String status,
            @JsonProperty("reviewed_by") UserRef reviewedBy,
            @JsonProperty("reviewed_at") LocalDateTime reviewedAt,
            @JsonProperty("review_note") String reviewNote,
            @JsonProperty("created_date") LocalDateTime createdDate,
            ReportAttachment attachment) {
        public ReportItem(long id, ProjectRef project, TaskRef task, UserRef submittedBy, String title, String content,
                          String attachmentUrl, String status, UserRef reviewedBy, LocalDateTime reviewedAt,
                          String reviewNote, LocalDateTime createdDate) {
            this(id, project, task, submittedBy, title, content, attachmentUrl, status, reviewedBy, reviewedAt,
                    reviewNote, createdDate, null);
        }
    }

    /** {@code POST /workspaces/{id}/reports/{reportId}/decision} (M9): APPROVED / REJECTED; từ chối phải ghi nhận xét. */
    public record ReportDecisionRequest(
            @NotBlank(message = "Chọn APPROVED hoặc REJECTED") String decision,
            @Size(max = 4000, message = "Nhận xét tối đa 4000 ký tự") String note) {
    }
    /** Tin nhắn trao đổi kỹ thuật trong workspace (FE-03 chat). */
    public record ChatMessage(
            long id,
            @JsonProperty("workspace_id") long workspaceId,
            UserRef sender,
            @JsonProperty("message_text") String messageText,
            @JsonProperty("created_date") LocalDateTime createdDate,
            @JsonProperty("edited_at") LocalDateTime editedAt,
            ChatAttachment attachment) {
        /** Tin chỉ có chữ. */
        public ChatMessage(long id, long workspaceId, UserRef sender, String messageText, LocalDateTime createdDate, LocalDateTime editedAt) {
            this(id, workspaceId, sender, messageText, createdDate, editedAt, null);
        }
    }

    /** File / ảnh đính kèm của một tin chat (migration 030); nội dung tải qua {@code GET /workspaces/{id}/attachments/{attachmentId}}. */
    public record ChatAttachment(
            long id,
            @JsonProperty("file_name") String fileName,
            @JsonProperty("content_type") String contentType,
            @JsonProperty("size_bytes") long sizeBytes,
            @JsonProperty("is_image") boolean image) {
    }

    /** Một mục trong "File & ảnh đã gửi" của workspace. */
    public record ChatAttachmentItem(
            ChatAttachment attachment,
            @JsonProperty("message_id") long messageId,
            UserRef sender,
            @JsonProperty("created_date") LocalDateTime createdDate) {
    }

    /**
     * Gửi tin nhắn mới vào kênh workspace. {@code client_message_id} (tuỳ chọn, 8–64 ký tự chữ, số, gạch) do client sinh cho mỗi lần soạn:
     * gửi lại đúng mã và nội dung sau khi mất phản hồi sẽ trả lại tin đã lưu thay vì tạo tin thứ hai (TD-73).
     */
    public record SendChatMessageRequest(
            @NotBlank(message = "Nội dung tin nhắn không được để trống") @Size(max = 2000, message = "Nội dung tối đa 2000 ký tự") String message,
            @JsonProperty("client_message_id")
            @Pattern(regexp = "^[A-Za-z0-9_-]{8,64}$", message = "Mã tin nhắn gồm 8–64 ký tự chữ, số, gạch ngang hoặc gạch dưới") String clientMessageId) {
    }

    // ------------------------------------------------------------------ phía thành viên (UC-21, UC-64, UC-66, UC-68)

    /** Workspace rút gọn gắn với task / project của thành viên. */
    public record WorkspaceRef(long id, String name, String status) {
    }

    /** Task được giao cho tôi, kèm workspace chứa nó. */
    public record MyTaskItem(WorkspaceRef workspace, TaskItem task) {
    }

    /** Project ACTIVE trong workspace ACTIVE mà tôi là thành viên: nơi nộp được báo cáo. */
    public record MyProject(long id, String name, WorkspaceRef workspace) {
    }

    /** {@code GET /my/work}: task được giao, báo cáo đã nộp và project nộp được báo cáo của người đang đăng nhập. */
    public record MyWork(List<MyTaskItem> tasks, List<ReportItem> reports, List<MyProject> projects) {
    }

    /** {@code PUT /my/tasks/{taskId}/progress}: người được giao cập nhật trạng thái (trừ DONE — Manager xác nhận) và tiến độ. */
    public record TaskProgressRequest(
            @NotBlank(message = "Chọn trạng thái task") String status,
            @JsonProperty("progress_pct") @NotNull(message = "Nhập tiến độ") @Min(value = 0, message = "Tiến độ từ 0 đến 100")
            @Max(value = 100, message = "Tiến độ từ 0 đến 100") Integer progressPct) {
    }

    /** {@code POST /my/reports}: nộp báo cáo công việc cho một project; gắn task (của tôi, cùng project) nếu có. */
    public record ReportSubmitRequest(
            @JsonProperty("project_id") @NotNull(message = "Chọn project") Long projectId,
            @JsonProperty("task_id") Long taskId,
            @NotBlank(message = "Tiêu đề báo cáo không được để trống") @Size(max = 255, message = "Tiêu đề tối đa 255 ký tự") String title,
            @NotBlank(message = "Nội dung báo cáo không được để trống") @Size(max = 10000, message = "Nội dung tối đa 10000 ký tự") String content,
            @JsonProperty("attachment_url") @Size(max = 1024, message = "Đường dẫn đính kèm tối đa 1024 ký tự") String attachmentUrl) {
    }
}
