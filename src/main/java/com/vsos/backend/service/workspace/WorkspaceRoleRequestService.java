package com.vsos.backend.service.workspace;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.workspace.WorkspaceRepository;
import com.vsos.backend.service.notification.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class WorkspaceRoleRequestService {
    private final Db db;
    private final WorkspaceRepository repo;
    private final WorkspaceService workspaces;
    private final NotificationService notifications;

    public WorkspaceRoleRequestService(Db db, WorkspaceRepository repo, WorkspaceService workspaces, NotificationService notifications) {
        this.db = db;
        this.repo = repo;
        this.workspaces = workspaces;
        this.notifications = notifications;
    }

    @Transactional
    public long request(long managerId, long workspaceId, long userId, String requestedRole) {
        var ws = workspaces.requireAccessible(managerId, "MANAGER", workspaceId);
        WorkspaceService.requireActiveForWrite(repo, ws);
        Row lockedWorkspace = db.first("SELECT manager_id FROM workspaces WHERE id=? FOR SHARE", workspaceId);
        if (lockedWorkspace == null || lockedWorkspace.lng("manager_id") != managerId)
            throw new NotFoundException("workspace");
        if (!WorkspaceService.MEMBER_ROLES.contains(requestedRole)) throw new InvalidRequestException("Chọn vai trò ENGINEER hoặc REVIEWER");
        var account = repo.findUser(userId);
        if (account == null) throw new NotFoundException("người dùng");
        if (!account.active() || !"EXPERIENCER".equals(account.role()) || repo.isMember(workspaceId, userId))
            throw new InvalidRequestException("Tài khoản không còn đủ điều kiện gửi yêu cầu");
        if (db.first("SELECT id FROM workspace_role_requests WHERE workspace_id=? AND pending_user_id=?", workspaceId, userId) != null)
            throw new InvalidRequestException("Tài khoản này đã có yêu cầu đang chờ duyệt trong workspace");
        long id = db.insert("INSERT INTO workspace_role_requests(workspace_id,user_id,requested_by_user_id,requested_role) VALUES (?,?,?,?)",
                workspaceId, userId, managerId, requestedRole);
        for (Row admin : db.list("SELECT u.id FROM users u JOIN roles r ON r.id=u.role_id WHERE r.code='ADMIN' AND u.is_active=TRUE")) {
            notifications.notify(admin.lng("id"), managerId, workspaceId, "SYSTEM", "Yêu cầu cấp vai trò workspace",
                    "Manager đề nghị cấp vai trò cho " + account.email() + " tại workspace " + ws.name()
                            + ". Xem yêu cầu tại Quản trị workspace.", "WORKSPACE", workspaceId);
        }
        AuditLog.event("workspace.role_request", "success", "workspace_id", workspaceId, "user_id", userId, "by", managerId);
        return id;
    }

    public List<Map<String, Object>> pending() {
        return db.list("""
                SELECT q.id, q.workspace_id, w.name AS workspace_name, q.user_id, u.email AS user_email,
                       CONCAT_WS(' ',u.last_name,u.middle_name,u.first_name) AS user_name,
                       q.requested_by_user_id, m.email AS manager_email, q.requested_role, q.created_date
                  FROM workspace_role_requests q JOIN workspaces w ON w.id=q.workspace_id
                  JOIN users u ON u.id=q.user_id JOIN users m ON m.id=q.requested_by_user_id
                 WHERE q.status='PENDING' ORDER BY q.id DESC LIMIT 100
                """).stream().map(Row::asMap).toList();
    }

    @Transactional
    public void decide(long adminId, long requestId, boolean approve) {
        Row request = db.first("SELECT * FROM workspace_role_requests WHERE id=? FOR UPDATE", requestId);
        if (request == null) throw new NotFoundException("yêu cầu");
        if (!"PENDING".equals(request.str("status"))) throw new InvalidRequestException("Yêu cầu đã được xử lý");
        long workspaceId = request.lng("workspace_id"), requesterId = request.lng("requested_by_user_id");
        var ws = workspaces.requireAccessible(adminId, "ADMIN", workspaceId);
        if (approve) {
            WorkspaceService.requireActiveForWrite(repo, ws);
            Row currentWorkspace = db.first("SELECT manager_id FROM workspaces WHERE id=? FOR SHARE", workspaceId);
            var requester = repo.findUser(requesterId);
            if (currentWorkspace == null || currentWorkspace.lng("manager_id") != requesterId || requester == null
                    || !requester.active() || !"MANAGER".equals(requester.role()))
                throw new InvalidRequestException("Manager gửi yêu cầu không còn quản lý workspace này");
            var account = repo.findUser(request.lng("user_id"));
            if (account == null || !account.active() || !"EXPERIENCER".equals(account.role()))
                throw new InvalidRequestException("Tài khoản không còn là Experiencer đang hoạt động");
            workspaces.addMember(adminId, "ADMIN", workspaceId, account.id(), request.str("requested_role"));
        }
        db.update("UPDATE workspace_role_requests SET status=?, decided_by_user_id=?, decided_at=CURRENT_TIMESTAMP WHERE id=?",
                approve ? "APPROVED" : "REJECTED", adminId, requestId);
        notifications.notify(requesterId, adminId, workspaceId, "SYSTEM",
                approve ? "Yêu cầu vai trò đã được duyệt" : "Yêu cầu vai trò đã bị từ chối",
                "Yêu cầu cho workspace " + ws.name() + (approve ? " đã được duyệt và thành viên đã được thêm." : " đã bị từ chối."),
                "WORKSPACE", workspaceId);
        AuditLog.event("workspace.role_decision", "success", "workspace_id", workspaceId, "request_id", requestId, "by", adminId);
    }
}
