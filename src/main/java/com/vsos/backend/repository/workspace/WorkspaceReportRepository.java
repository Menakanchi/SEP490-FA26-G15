package com.vsos.backend.repository.workspace;

import com.vsos.backend.dto.workspace.WorkspaceDtos.ProjectRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ReportItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ReportAttachment;
import com.vsos.backend.dto.workspace.WorkspaceDtos.TaskRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.UserRef;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Câu SQL của báo cáo công việc theo project (M8, M9 — bảng {@code task_reports}). Báo cáo thuộc workspace qua {@code projects.workspace_id}.
 * SQL thuần qua {@link Db}; tham gia transaction của service gọi nó.
 */
@Repository
public class WorkspaceReportRepository {

    private static final String SELECT = """
            SELECT r.id, r.report_title, r.report_content, r.attachment_url, r.status, r.reviewed_at, r.review_note, r.created_date,
                   a.file_name AS attachment_file_name, a.size_bytes AS attachment_size_bytes,
                   p.id AS project_id, p.name AS project_name,
                   t.id AS task_id, t.title AS task_title,
                   s.id AS submitter_id, CONCAT_WS(' ', s.last_name, s.middle_name, s.first_name) AS submitter_name, s.email AS submitter_email,
                   v.id AS reviewer_id, CONCAT_WS(' ', v.last_name, v.middle_name, v.first_name) AS reviewer_name, v.email AS reviewer_email
              FROM task_reports r
              JOIN projects p ON p.id = r.project_id
              JOIN users s ON s.id = r.submitted_by_user_id
              LEFT JOIN workspace_tasks t ON t.id = r.task_id
              LEFT JOIN task_report_attachments a ON a.report_id = r.id
              LEFT JOIN users v ON v.id = r.reviewed_by_user_id
            """;

    private final Db db;

    public WorkspaceReportRepository(Db db) {
        this.db = db;
    }

    /** Báo cáo của các project trong workspace, lọc tuỳ chọn theo trạng thái / project. Chờ duyệt trước, rồi mới nhất trước. */
    public List<ReportItem> list(long workspaceId, String status, Long projectId) {
        StringBuilder sql = new StringBuilder(SELECT).append(" WHERE p.workspace_id = ?");
        List<Object> args = new ArrayList<>(List.of(workspaceId));
        if (status != null) {
            sql.append(" AND r.status = ?");
            args.add(status);
        }
        if (projectId != null) {
            sql.append(" AND r.project_id = ?");
            args.add(projectId);
        }
        sql.append(" ORDER BY r.created_date DESC, r.id DESC");
        return db.list(sql.toString(), args.toArray()).stream().map(WorkspaceReportRepository::toItem).toList();
    }

    /** Báo cáo người này đã nộp ở mọi workspace: chờ duyệt trước, rồi mới nhất trước. */
    public List<ReportItem> listSubmittedBy(long userId) {
        return db.list(SELECT + " WHERE r.submitted_by_user_id = ? ORDER BY r.created_date DESC, r.id DESC", userId)
                .stream().map(WorkspaceReportRepository::toItem).toList();
    }

    /** Báo cáo thuộc workspace, hoặc null. */
    public ReportItem find(long workspaceId, long reportId) {
        Row row = db.first(SELECT + " WHERE p.workspace_id = ? AND r.id = ?", workspaceId, reportId);
        return row == null ? null : toItem(row);
    }

    /**
     * Chốt quyết định chỉ khi báo cáo còn SUBMITTED: hai người duyệt cùng lúc thì người sau không ghi đè (trả false).
     * Ghi đủ người duyệt + lúc duyệt cùng một câu để thoả {@code ck_tr_review}.
     */
    public boolean decide(long reportId, String status, long reviewerId, String note, LocalDateTime at) {
        return db.update("""
                UPDATE task_reports
                   SET status = ?, reviewed_by_user_id = ?, reviewed_at = ?, review_note = ?
                 WHERE id = ? AND status = 'SUBMITTED'
                """, status, reviewerId, at, note, reportId) == 1;
    }

    /** Hoàn tất đúng task gắn với báo cáo đã duyệt trong workspace, cùng transaction với quyết định. */
    public boolean completeTaskForApprovedReport(long workspaceId, long reportId) {
        // Lock the task while verifying the assignee: a report from a previous assignee
        // must not complete the work subsequently given to someone else.
        Object taskId = db.scalar("""
                SELECT t.id FROM workspace_tasks t
                  JOIN task_reports r ON r.task_id = t.id AND r.project_id = t.project_id
                  JOIN projects p ON p.id = r.project_id AND p.workspace_id = t.workspace_id
                 WHERE r.id = ? AND r.status = 'APPROVED' AND p.workspace_id = ?
                   AND t.assigned_to_user_id = r.submitted_by_user_id
                 FOR UPDATE
                """, reportId, workspaceId);
        if (taskId == null) {
            return false;
        }
        db.update("""
                UPDATE workspace_tasks t
                  JOIN task_reports r ON r.task_id = t.id AND r.project_id = t.project_id
                  JOIN projects p ON p.id = r.project_id AND p.workspace_id = t.workspace_id
                   SET t.status = 'DONE', t.progress_pct = 100
                 WHERE r.id = ? AND r.status = 'APPROVED' AND p.workspace_id = ?
                   AND t.assigned_to_user_id = r.submitted_by_user_id
                """, reportId, workspaceId);
        return true;
    }

    private static ReportItem toItem(Row r) {
        return new ReportItem(r.lng("id"),
                new ProjectRef(r.lng("project_id"), r.str("project_name")),
                r.isNull("task_id") ? null : new TaskRef(r.lng("task_id"), r.str("task_title")),
                new UserRef(r.lng("submitter_id"), r.str("submitter_name"), r.str("submitter_email")),
                r.str("report_title"), r.str("report_content"), r.str("attachment_url"), r.str("status"),
                r.isNull("reviewer_id") ? null : new UserRef(r.lng("reviewer_id"), r.str("reviewer_name"), r.str("reviewer_email")),
                r.ts("reviewed_at"), r.str("review_note"), r.ts("created_date"),
                r.isNull("attachment_file_name") ? null : new ReportAttachment(r.str("attachment_file_name"), r.lng("attachment_size_bytes")));
    }
    /** Nộp báo cáo công việc mới. */
    public long insert(long projectId, Long taskId, long submitterId, String title, String content, String attachmentUrl) {
        return db.insert("""
                INSERT INTO task_reports (project_id, task_id, submitted_by_user_id, report_title, report_content, attachment_url, status)
                VALUES (?, ?, ?, ?, ?, ?, 'SUBMITTED')
                """, projectId, taskId, submitterId, title, content, attachmentUrl);
    }

    public void insertAttachment(long reportId, String name, String contentType, byte[] content) {
        db.update("INSERT INTO task_report_attachments (report_id, file_name, content_type, size_bytes, content) VALUES (?, ?, ?, ?, ?)",
                reportId, name, contentType, content.length, content);
    }

    public Row attachment(long reportId) {
        return db.first("SELECT file_name, content_type, content FROM task_report_attachments WHERE report_id = ?", reportId);
    }

    /** Workspace chứa báo cáo (qua project), hoặc null. */
    public Long workspaceOf(long reportId) {
        Object id = db.scalar("SELECT p.workspace_id FROM task_reports r JOIN projects p ON p.id = r.project_id WHERE r.id = ?", reportId);
        return id == null ? null : ((Number) id).longValue();
    }

    /** Báo cáo theo id. */
    public ReportItem findById(long reportId) {
        Row row = db.first(SELECT + " WHERE r.id = ?", reportId);
        return row == null ? null : toItem(row);
    }

    /** Báo cáo người dùng này đã nộp, chỉ trong workspace người đó còn là thành viên. */
    public List<ReportItem> listForSubmitter(long submitterId, String status, Long projectId) {
        StringBuilder sql = new StringBuilder(SELECT).append("""
                 WHERE r.submitted_by_user_id = ?
                   AND EXISTS (SELECT 1 FROM workspace_members wm WHERE wm.workspace_id = p.workspace_id AND wm.user_id = r.submitted_by_user_id)
                """);
        List<Object> args = new ArrayList<>(List.of(submitterId));
        if (status != null) {
            sql.append(" AND r.status = ?");
            args.add(status);
        }
        if (projectId != null) {
            sql.append(" AND r.project_id = ?");
            args.add(projectId);
        }
        sql.append(" ORDER BY r.created_date DESC, r.id DESC");
        return db.list(sql.toString(), args.toArray()).stream().map(WorkspaceReportRepository::toItem).toList();
    }
}
