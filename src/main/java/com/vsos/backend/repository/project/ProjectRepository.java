package com.vsos.backend.repository.project;

import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import com.vsos.backend.exception.project.ProjectException;

import static com.vsos.backend.exception.project.ProjectError.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
public class ProjectRepository {

    private static final String DEFAULT_VEHICLE = "vehicle.audi.etron";

    private static final String SELECT = """
            SELECT p.*, w.status AS workspace_status, COALESCE(NULLIF(m.display_name, ''), m.carla_blueprint_id) AS vehicle_name,
                   COALESCE(NULLIF(b.label, ''), CONCAT('v', b.version_no)) AS baseline_label,
                   (SELECT COUNT(*) FROM scenarios s WHERE s.project_id = p.id) AS family_count,
                   (SELECT COUNT(*) FROM simulation_runs r WHERE r.project_id = p.id) AS run_count,
                   (SELECT COUNT(*) FROM regression_tests t WHERE t.project_id = p.id) AS regression_count,
                   (SELECT COUNT(*) FROM simulation_runs r WHERE r.project_id = p.id AND r.status IN ('PENDING','RUNNING','PAUSED'))
                   + (SELECT COUNT(*) FROM optimization_runs o WHERE o.project_id = p.id AND o.status IN ('PENDING','RUNNING'))
                   + (SELECT COUNT(*) FROM regression_tests t WHERE t.project_id = p.id AND t.execution_status IN ('PENDING','RUNNING'))
                     AS running_work
              FROM projects p
              LEFT JOIN workspaces w ON w.id = p.workspace_id
              LEFT JOIN carla_vehicle_models m ON m.id = p.carla_vehicle_model_id
              LEFT JOIN aeb_versions b ON b.project_id = p.id AND b.status = 'BASELINE'
            """;

    private final Db db;

    public Row find(long projectId) {
        return db.first(SELECT + " WHERE p.id = ?", projectId);
    }

    private static final String PERSONAL = " WHERE p.workspace_id IS NULL AND p.created_by_user_id = ? AND p.status = ? AND p.name LIKE ?";
    private static final String ACCESSIBLE_WORKSPACE = " WHERE p.status = ? AND p.name LIKE ?"
            + " AND ((p.workspace_id IS NULL AND p.created_by_user_id = ?) OR EXISTS"
            + " (SELECT 1 FROM workspace_members wm WHERE wm.workspace_id = p.workspace_id AND wm.user_id = ?))";

    public List<Row> pagePersonal(long ownerId, String status, String query, int limit, int offset) {
        return db.list(SELECT + PERSONAL + " ORDER BY p.updated_at DESC, p.id DESC LIMIT ? OFFSET ?", ownerId, status, like(query), limit, offset);
    }

    public int countPersonal(long ownerId, String status, String query) {
        return ((Number) db.scalar("SELECT COUNT(*) FROM projects p" + PERSONAL, ownerId, status, like(query))).intValue();
    }

    public List<Row> pageAccessibleToEngineer(long userId, String status, String query, int limit, int offset) {
        return db.list(SELECT + ACCESSIBLE_WORKSPACE + " ORDER BY p.updated_at DESC, p.id DESC LIMIT ? OFFSET ?", status, like(query), userId, userId, limit, offset);
    }

    public int countAccessibleToEngineer(long userId, String status, String query) {
        return ((Number) db.scalar("SELECT COUNT(*) FROM projects p" + ACCESSIBLE_WORKSPACE, status, like(query), userId, userId)).intValue();
    }

    private static String like(String query) {
        return "%" + query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    public Row row(long projectId) {
        return db.first("SELECT * FROM projects WHERE id = ?", projectId);
    }

    public Row latestActivePersonal(long ownerId) {
        return db.first("""
                SELECT * FROM projects WHERE workspace_id IS NULL AND created_by_user_id = ? AND status = 'ACTIVE'
                 ORDER BY updated_at DESC, id DESC LIMIT 1
                """, ownerId);
    }

    public Row firstActiveTeamProject() {
        return db.first("SELECT p.*, w.status AS workspace_status FROM projects p JOIN workspaces w ON w.id = p.workspace_id "
                + "WHERE p.status = 'ACTIVE' AND w.status = 'ACTIVE' ORDER BY p.id LIMIT 1");
    }

    public String existingName(long ownerId, String name, long exceptProjectId) {
        Row row = db.first("SELECT name FROM projects WHERE workspace_id IS NULL AND created_by_user_id = ? AND name = ? AND id <> ?",
                ownerId, name, exceptProjectId);
        return row == null ? null : row.str("name");
    }

    /** Tên project là duy nhất trong workspace (khác nhau về chữ hoa/thường vẫn là trùng theo collation của cột). */
    public String existingNameInWorkspace(long workspaceId, String name, long exceptProjectId) {
        Row row = db.first("SELECT name FROM projects WHERE workspace_id = ? AND name = ? AND id <> ?", workspaceId, name, exceptProjectId);
        return row == null ? null : row.str("name");
    }

    /** Thành viên (mọi vai trò) của workspace đang hoạt động: điều kiện để Kỹ sư tạo project trong workspace đó. */
    public boolean isActiveWorkspaceMember(long userId, long workspaceId) {
        return db.first("""
                SELECT 1 AS ok FROM workspace_members m JOIN workspaces w ON w.id = m.workspace_id
                 WHERE m.user_id = ? AND m.workspace_id = ? AND w.status = 'ACTIVE'
                """, userId, workspaceId) != null;
    }

    /** Khoá workspace khi Manager tạo hoặc thay đổi project; không dựa vào người tạo project. */
    public boolean lockActiveManagedWorkspace(long managerId, long workspaceId) {
        return db.first("SELECT id FROM workspaces WHERE id = ? AND manager_id = ? AND status = 'ACTIVE' FOR UPDATE",
                workspaceId, managerId) != null;
    }

    public Row lockProject(long projectId) {
        return db.first("SELECT id, workspace_id FROM projects WHERE id = ? FOR UPDATE", projectId);
    }

    private static final String FULL_NAME = "CONCAT_WS(' ', %1$s.last_name, %1$s.middle_name, %1$s.first_name)";

    /** Thành viên đã được thêm vào project, mới thêm trước. */
    public List<Row> projectMembers(long projectId) {
        return db.list("""
                SELECT u.id AS user_id, %s AS full_name, u.email, r.code AS role, pm.joined_at, %s AS added_by_name
                  FROM project_members pm
                  JOIN users u ON u.id = pm.user_id
                  JOIN roles r ON r.id = u.role_id
                  LEFT JOIN users a ON a.id = pm.added_by_user_id
                 WHERE pm.project_id = ?
                 ORDER BY pm.joined_at DESC, pm.id DESC
                """.formatted(FULL_NAME.formatted("u"), FULL_NAME.formatted("a")), projectId);
    }

    /** Thành viên đang hoạt động của workspace mà chưa nằm trong project. */
    public List<Row> memberCandidates(long projectId, long workspaceId) {
        return db.list("""
                SELECT u.id AS user_id, %s AS full_name, u.email, r.code AS role
                  FROM workspace_members wm
                  JOIN users u ON u.id = wm.user_id
                  JOIN roles r ON r.id = u.role_id
                 WHERE wm.workspace_id = ? AND u.is_active = TRUE
                   AND NOT EXISTS (SELECT 1 FROM project_members pm WHERE pm.project_id = ? AND pm.user_id = u.id)
                 ORDER BY full_name, u.id
                """.formatted(FULL_NAME.formatted("u")), workspaceId, projectId);
    }

    /** Khoá dòng thành viên workspace đang hoạt động; false nếu người này không còn trong workspace. */
    public boolean lockActiveWorkspaceMemberAccount(long workspaceId, long userId) {
        return db.first("""
                SELECT 1 AS ok FROM workspace_members wm JOIN users u ON u.id = wm.user_id
                 WHERE wm.workspace_id = ? AND wm.user_id = ? AND u.is_active = TRUE FOR UPDATE
                """, workspaceId, userId) != null;
    }

    /**
     * Thêm một thành viên; true nếu vừa thêm, false nếu người này đã ở trong project (giữ nguyên dòng cũ, không báo lại).
     * Gọi khi đã khoá dòng project ({@link #lockProject}) nên hai lượt thêm cùng lúc không chen nhau.
     */
    public boolean addProjectMember(long projectId, long workspaceId, long userId, long addedBy) {
        if (db.first("SELECT 1 AS ok FROM project_members WHERE project_id = ? AND user_id = ?", projectId, userId) != null) return false;
        db.update("INSERT INTO project_members (project_id, workspace_id, user_id, added_by_user_id) VALUES (?, ?, ?, ?)",
                projectId, workspaceId, userId, addedBy);
        return true;
    }

    public boolean isProjectMember(long projectId, long userId) {
        return db.first("SELECT 1 AS ok FROM project_members WHERE project_id = ? AND user_id = ?", projectId, userId) != null;
    }

    /** Người này có ở workspace không (mọi trạng thái workspace: người đã ở workspace lưu trữ vẫn xem được lịch sử). */
    public boolean isWorkspaceMember(long workspaceId, long userId) {
        return db.first("SELECT 1 AS ok FROM workspace_members WHERE workspace_id = ? AND user_id = ?", workspaceId, userId) != null;
    }

    /** Tên workspace và tên Manager được gán, để viết nội dung thông báo. */
    public Row workspaceInfo(long workspaceId) {
        return db.first("""
                SELECT w.name, %s AS manager_name
                  FROM workspaces w JOIN users u ON u.id = w.manager_id
                 WHERE w.id = ?
                """.formatted(FULL_NAME.formatted("u")), workspaceId);
    }

    /** Task chưa xong của người này trong project (ADR-084), cũ nhất trước; {@code lock} khoá các dòng khi sắp bỏ người nhận. */
    public List<Row> openTasksOf(long projectId, long userId, boolean lock) {
        return db.list("""
                SELECT t.id, t.title, t.status, t.priority, t.progress_pct, t.due_date, t.started_at,
                       (t.due_date IS NOT NULL AND t.due_date < CURDATE()) AS overdue
                  FROM workspace_tasks t
                 WHERE t.project_id = ? AND t.assigned_to_user_id = ? AND t.status <> 'DONE'
                 ORDER BY t.id
                """ + (lock ? " FOR UPDATE" : ""), projectId, userId);
    }

    /** Bỏ người nhận khỏi task chưa xong của người này trong project; ngày bắt đầu về NULL, tiến độ giữ nguyên. Trả số task. */
    public int unassignOpenTasksOf(long projectId, long userId) {
        return db.update("""
                UPDATE workspace_tasks SET assigned_to_user_id = NULL, started_at = NULL
                 WHERE project_id = ? AND assigned_to_user_id = ? AND status <> 'DONE'
                """, projectId, userId);
    }

    public int removeProjectMember(long projectId, long userId) {
        return db.update("DELETE FROM project_members WHERE project_id = ? AND user_id = ?", projectId, userId);
    }

    /** Lock membership and workspace state while applying a project management change. */
    public boolean lockActiveWorkspaceMember(long userId, long workspaceId) {
        return db.first("""
                SELECT 1 AS ok FROM workspace_members m JOIN workspaces w ON w.id = m.workspace_id
                 WHERE m.user_id = ? AND m.workspace_id = ? AND w.status = 'ACTIVE' FOR UPDATE
                """, userId, workspaceId) != null;
    }

    public Long supportedVehicle(Long vehicleId) {
        Row row = vehicleId == null
                ? db.first("SELECT id FROM carla_vehicle_models WHERE is_supported = TRUE AND is_hidden = FALSE ORDER BY carla_blueprint_id = ? DESC, id LIMIT 1",
                DEFAULT_VEHICLE)
                : db.first("SELECT id FROM carla_vehicle_models WHERE id = ? AND is_supported = TRUE AND is_hidden = FALSE", vehicleId);
        return row == null ? null : row.lng("id");
    }

    public List<Row> supportedVehicles() {
        return db.list("""
                SELECT id, COALESCE(NULLIF(display_name, ''), carla_blueprint_id) AS name, carla_blueprint_id = ? AS is_default,
                       length_m, width_m, mass_kg, max_brake_decel_mps2
                  FROM carla_vehicle_models WHERE is_supported = TRUE AND is_hidden = FALSE ORDER BY is_default DESC, name
                """, DEFAULT_VEHICLE);
    }

    public Row journeySummary(long projectId) {
        return db.first("""
                SELECT b.id AS baseline_id, COALESCE(NULLIF(b.label, ''), CONCAT('v', b.version_no)) AS baseline_label,
                       (SELECT COUNT(*) FROM aeb_versions v WHERE v.project_id = p.id AND v.status IN ('BASELINE','ARCHIVED')) AS rounds,
                       (SELECT COUNT(*) FROM aeb_versions v
                         WHERE v.project_id = p.id AND v.parent_version_id = b.id AND v.source <> 'OPTIMIZATION') AS candidates,
                       (SELECT COUNT(*) FROM optimization_runs o
                         WHERE o.project_id = p.id AND o.base_aeb_version_id = b.id AND o.status = 'COMPLETED') AS optimizations,
                       (SELECT COUNT(*) FROM scenarios s WHERE s.project_id = p.id) AS families,
                       (SELECT COUNT(*) FROM analysis_results a
                         WHERE a.project_id = p.id AND a.aeb_version_id = b.id AND a.analysis_type = 'BASELINE_DATASET'
                           AND a.status = 'COMPLETED') AS datasets,
                       (SELECT COUNT(*) FROM optimization_runs o
                         WHERE o.project_id = p.id AND o.base_aeb_version_id = b.id AND o.status IN ('PENDING','RUNNING'))
                         AS optimizations_running,
                       (SELECT COUNT(*) FROM regression_tests t
                         WHERE t.project_id = p.id AND t.baseline_aeb_version_id = b.id AND t.execution_status IN ('PENDING','RUNNING'))
                         AS regressions_running,
                       (SELECT COUNT(*) FROM regression_tests t
                         WHERE t.project_id = p.id AND t.baseline_aeb_version_id = b.id AND t.execution_status = 'COMPLETED')
                         AS regressions_completed,
                       (SELECT t.id FROM regression_tests t
                         WHERE t.project_id = p.id AND t.baseline_aeb_version_id = b.id AND t.execution_status = 'COMPLETED'
                         ORDER BY t.id DESC LIMIT 1) AS last_regression_id,
                       (SELECT t.verdict FROM regression_tests t
                         WHERE t.project_id = p.id AND t.baseline_aeb_version_id = b.id AND t.execution_status = 'COMPLETED'
                         ORDER BY t.id DESC LIMIT 1) AS last_verdict,
                       GREATEST(p.updated_at,
                                COALESCE((SELECT MAX(COALESCE(r.ended_at, r.queued_at)) FROM simulation_runs r WHERE r.project_id = p.id),
                                         p.updated_at),
                                COALESCE((SELECT MAX(s.updated_at) FROM scenarios s WHERE s.project_id = p.id), p.updated_at),
                                COALESCE((SELECT MAX(t.created_date) FROM regression_tests t WHERE t.project_id = p.id), p.updated_at))
                         AS last_activity_at
                  FROM projects p
                  LEFT JOIN aeb_versions b ON b.project_id = p.id AND b.status = 'BASELINE'
                 WHERE p.id = ?
                """, projectId);
    }

    public Map<Long, Long> currentVariantFamilies(long projectId) {
        Map<Long, Long> out = new HashMap<>();
        db.list("""
                SELECT v.id, s.id AS scenario_id FROM scenario_versions v JOIN scenarios s ON s.id = v.scenario_id
                 WHERE s.project_id = ?
                   AND v.parent_version_id = (SELECT MAX(b.id) FROM scenario_versions b
                                               WHERE b.scenario_id = s.id AND b.source <> 'GENERATED')
                """, projectId).forEach(r -> out.put(r.lng("id"), r.lng("scenario_id")));
        return out;
    }

    public List<Row> latestBaselineRuns(long projectId, long baselineVersionId, String simulatorVersion) {
        return db.list("""
                SELECT r.scenario_version_id, r.status, r.collision_occurred, r.min_ttc_s, r.min_distance_m, r.is_false_positive
                  FROM simulation_runs r
                 WHERE r.project_id = ? AND r.purpose = 'BASELINE' AND r.aeb_mode = 'ON' AND r.aeb_version_id = ? AND r.simulator_version = ?
                   AND r.id = (SELECT MAX(x.id) FROM simulation_runs x
                                WHERE x.project_id = r.project_id AND x.purpose = 'BASELINE' AND x.aeb_mode = 'ON' AND x.aeb_version_id = r.aeb_version_id
                                  AND x.simulator_version = r.simulator_version AND x.scenario_version_id = r.scenario_version_id)
                """, projectId, baselineVersionId, simulatorVersion);
    }

    /** Project cá nhân của Experiencer (không thuộc workspace). */
    public long insert(String name, String description, long ownerId, long vehicleId, LocalDateTime now) {
        return insertInWorkspace(null, name, description, ownerId, vehicleId, now);
    }

    /** {@code workspaceId == null}: project cá nhân. Cả hai loại đều có baseline AEB v1.0 ngay từ đầu. */
    @Transactional
    public long insertInWorkspace(Long workspaceId, String name, String description, long ownerId, long vehicleId, LocalDateTime now) {
        long projectId = db.insert("""
                INSERT INTO projects (workspace_id, name, description, status, created_by_user_id, carla_vehicle_model_id, created_date, updated_at)
                VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """, workspaceId, name, description, ownerId, vehicleId, now, now);
        long versionId = db.insert("""
                INSERT INTO aeb_versions (project_id, version_no, label, source, status, notes, created_by_user_id, created_date)
                VALUES (?, 1, 'v1.0', 'MANUAL', 'BASELINE', 'Initial baseline', ?, ?)
                """, projectId, ownerId, now);
        db.update("""
                INSERT INTO aeb_parameter_values (aeb_version_id, parameter_id, param_value)
                SELECT ?, id, IF(code = 'TTC_THRESHOLD', 1.5, default_value) FROM aeb_parameters  -- TTC 1,5 s kể cả DB chưa chạy migration 018
                """, versionId);
        return projectId;
    }

    public void update(long projectId, String name, String description, Long vehicleId, LocalDateTime now) {
        db.update("UPDATE projects SET name = ?, description = ?, carla_vehicle_model_id = ?, updated_at = ? WHERE id = ?",
                name, description, vehicleId, now, projectId);
    }

    public void setStatus(long projectId, String status, LocalDateTime now) {
        db.update("UPDATE projects SET status = ?, updated_at = ? WHERE id = ?", status, now, projectId);
    }

    public void appendVersionNote(long versionId, String note) {
        db.update("UPDATE aeb_versions SET notes = CONCAT_WS(?, NULLIF(notes, ''), ?) WHERE id = ?", "\n\n", note, versionId);
    }

    public List<Long> runIds(long projectId) {
        return db.list("SELECT id FROM simulation_runs WHERE project_id = ?", projectId).stream().map(r -> r.lng("id")).toList();
    }

    @Transactional
    public List<Long> delete(long projectId, long userId, String confirmedName, String storageId) {
        return deleteLocked(projectId, userId, null, confirmedName, storageId);
    }

    @Transactional
    public List<Long> deleteManaged(long workspaceId, long projectId, long managerId, String confirmedName, String storageId) {
        if (!lockActiveManagedWorkspace(managerId, workspaceId)) throw new ProjectException(WORKSPACE_NOT_MANAGER, workspaceId);
        return deleteLocked(projectId, managerId, workspaceId, confirmedName, storageId);
    }

    private List<Long> deleteLocked(long projectId, long userId, Long workspaceId, String confirmedName, String storageId) {
        Row project = db.first("SELECT id, name, workspace_id, created_by_user_id FROM projects WHERE id = ? FOR UPDATE", projectId);
        if (project == null) throw new ProjectException(PROJECT_NOT_FOUND, projectId);
        boolean authorized = workspaceId == null
                ? project.get("workspace_id") == null && project.lng("created_by_user_id") == userId
                : workspaceId.equals(project.getLong("workspace_id"));
        if (!authorized)
            throw new ProjectException(workspaceId == null ? PROJECT_NOT_YOURS : PROJECT_NOT_FOUND, projectId);
        if (confirmedName == null || !confirmedName.strip().equals(project.str("name")))
            throw new ProjectException(CONFIRM_NAME_MISMATCH, project.str("name"));
        if (workspaceId != null && db.first("SELECT id FROM task_reports WHERE project_id = ? LIMIT 1 FOR UPDATE", projectId) != null)
            throw new ProjectException(PROJECT_HAS_REPORTS, project.str("name"));
        List<Row> runs = db.list("SELECT id, status FROM simulation_runs WHERE project_id = ? FOR UPDATE", projectId);
        List<Row> optimizations = db.list("SELECT id, status FROM optimization_runs WHERE project_id = ? FOR UPDATE", projectId);
        List<Row> regressions = db.list("SELECT id, execution_status FROM regression_tests WHERE project_id = ? FOR UPDATE", projectId);
        long active = runs.stream().filter(r -> List.of("PENDING", "RUNNING", "PAUSED").contains(r.str("status"))).count()
                + optimizations.stream().filter(r -> List.of("PENDING", "RUNNING").contains(r.str("status"))).count()
                + regressions.stream().filter(r -> List.of("PENDING", "RUNNING").contains(r.str("execution_status"))).count();
        if (active > 0) throw new ProjectException(PROJECT_BUSY, project.str("name"), active);
        List<Long> runIds = runs.stream().map(r -> r.lng("id")).toList();
        if (!runIds.isEmpty()) {
            Row binding = db.first("SELECT storage_id FROM project_local_storage WHERE id = 1 FOR SHARE");
            if (storageId == null || binding == null || !storageId.equals(binding.str("storage_id")))
                throw new ProjectException(STORAGE_NOT_READY);
        }
        for (long runId : runIds) {
            db.update("INSERT INTO project_local_cleanup (run_id, storage_id) VALUES (?, ?)", runId, storageId);
        }
        db.update("DELETE FROM fa_json_handoffs WHERE project_id = ?", projectId);
        db.update("DELETE FROM fa_json_reports WHERE project_id = ?", projectId);
        db.update("DELETE FROM fa_json_executions WHERE project_id = ?", projectId);
        db.update("DELETE FROM fa_json_sources WHERE project_id = ?", projectId);
        db.update("DELETE FROM engineering_recommendations WHERE project_id = ?", projectId);
        db.update("DELETE FROM regression_test_items WHERE regression_test_id IN (SELECT id FROM regression_tests WHERE project_id = ?)",
                projectId);
        db.update("DELETE FROM simulation_runs WHERE project_id = ? ORDER BY id DESC", projectId);
        db.update("DELETE FROM analysis_results WHERE project_id = ?", projectId);
        db.update("DELETE FROM regression_tests WHERE project_id = ?", projectId);
        db.update("DELETE FROM optimization_runs WHERE project_id = ?", projectId);
        db.update("DELETE FROM scenario_versions WHERE scenario_id IN (SELECT id FROM scenarios WHERE project_id = ?) ORDER BY id DESC",
                projectId);
        db.update("DELETE FROM scenarios WHERE project_id = ?", projectId);
        db.update("DELETE FROM aeb_versions WHERE project_id = ? ORDER BY id DESC", projectId);
        // Thông báo thêm / gỡ thành viên trỏ tới project này; xóa cùng project để người nhận không bấm vào đường dẫn chết.
        db.update("DELETE FROM notifications WHERE reference_type = 'PROJECT' AND reference_id = ?", projectId);
        db.update("DELETE FROM projects WHERE id = ?", projectId);
        return runIds;
    }
}
