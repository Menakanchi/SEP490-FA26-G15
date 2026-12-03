package com.vsos.backend.service.project;

import com.vsos.backend.common.Vs;
import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.dto.project.ProjectDtos.AdoptRequest;
import com.vsos.backend.dto.project.ProjectDtos.JourneyCounts;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStatus;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStep;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStepKey;
import com.vsos.backend.dto.project.ProjectDtos.OpenTaskItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectJourney;
import com.vsos.backend.dto.project.ProjectDtos.ProjectMemberCandidate;
import com.vsos.backend.dto.project.ProjectDtos.ProjectMemberItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectMembers;
import com.vsos.backend.dto.project.ProjectDtos.ProjectList;
import com.vsos.backend.dto.project.ProjectDtos.ProjectRequest;
import com.vsos.backend.dto.project.ProjectDtos.VehicleOption;
import com.vsos.backend.dto.regression.RegressionRecords.RegressionTestRow;
import com.vsos.backend.exception.project.ProjectError;
import com.vsos.backend.exception.project.ProjectException;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.project.ProjectRepository;
import com.vsos.backend.repository.workspace.WorkspaceTaskRepository;
import com.vsos.backend.repository.regression.RegressionRepository;
import com.vsos.backend.service.notification.NotificationService;
import com.vsos.backend.service.regression.RegressionCodes;
import com.vsos.backend.service.regression.RegressionService;
import com.vsos.backend.service.simulation.RunService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.DONE;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.FAILED;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.RUNNING;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.TODO;
import static com.vsos.backend.exception.project.ProjectError.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {

    public static final int PAGE_SIZE_MAX = 50;
    public static final int NAME_MAX = 150;
    public static final int DESCRIPTION_MAX = 2000;
    /** Lý do "Dùng làm baseline" được nối vào {@code aeb_versions.notes} (TEXT); giới hạn để không vượt cột. */
    public static final int REASON_MAX = 2000;

    private static final String ACTIVE = "ACTIVE";
    private static final String ARCHIVED = "ARCHIVED";
    private static final Set<String> RUN_ACTIVE = Set.of("PENDING", "RUNNING", "PAUSED");
    private static final Set<String> RUN_FAILED = Set.of("FAILED", "STOPPED");
    private static final Set<String> TEST_ACTIVE = Set.of("PENDING", "RUNNING");

    private final ProjectRepository projects;
    private final RunService runs;
    private final RegressionRepository regressions;
    private final ProjectLocalCleanup cleanup;
    private final NotificationService notifications;

    public static void requireOwner(Row project, Object projectId, long userId) {
        if (project == null) {
            throw new ProjectException(PROJECT_NOT_FOUND, projectId);
        }
        if (project.get("workspace_id") != null || project.lng("created_by_user_id") != userId) {
            throw new ProjectException(PROJECT_NOT_YOURS, projectId);
        }
    }

    public ProjectList list(long userId, String status, String query, int page, int pageSize) {
        return list(userId, false, status, query, page, pageSize);
    }

    public ProjectList list(long userId, boolean engineer, String status, String query, int page, int pageSize) {
        if (!ACTIVE.equals(status) && !ARCHIVED.equals(status)) {
            throw new Vs.InvalidRequestException("status phải là ACTIVE hoặc ARCHIVED");
        }
        if (page < 1 || pageSize < 1 || pageSize > PAGE_SIZE_MAX) {
            throw new Vs.InvalidRequestException("page phải ≥ 1 và page_size trong khoảng 1–" + PAGE_SIZE_MAX);
        }
        String q = query == null ? "" : query.strip();
        if (engineer) {
            List<ProjectItem> items = projects.pageAccessibleToEngineer(userId, status, q, pageSize, (page - 1) * pageSize).stream().map(this::toItem).toList();
            return new ProjectList(items, projects.countAccessibleToEngineer(userId, status, q), page, pageSize,
                    projects.countAccessibleToEngineer(userId, ACTIVE, q), projects.countAccessibleToEngineer(userId, ARCHIVED, q));
        }
        List<ProjectItem> items = projects.pagePersonal(userId, status, q, pageSize, (page - 1) * pageSize).stream().map(this::toItem).toList();
        return new ProjectList(items, projects.countPersonal(userId, status, q), page, pageSize, projects.countPersonal(userId, ACTIVE, q),
                projects.countPersonal(userId, ARCHIVED, q));
    }

    public List<VehicleOption> vehicles() {
        return projects.supportedVehicles().stream()
                .map(v -> new VehicleOption(v.lng("id"), v.str("name"), v.bool("is_default"), v.dbl("length_m"), v.dbl("width_m"),
                        v.dbl("mass_kg"), v.dbl("max_brake_decel_mps2")))
                .toList();
    }

    public ProjectItem get(long userId, long projectId) {
        return toItem(owned(userId, projectId));
    }

    public ProjectJourney journey(long userId, long projectId) {
        requireOwner(projects.row(projectId), projectId, userId);
        return journeyOf(projectId);
    }

    /** Project cá nhân của Experiencer. */
    public ProjectItem create(long userId, ProjectRequest body) {
        String name = validName(userId, body.name(), 0);
        String description = validDescription(body.description());
        long vehicleId = supportedVehicle(body.vehicleId());
        long projectId = projects.insert(name, description, userId, vehicleId, Vs.now());
        AuditLog.event("project.create", "success", "project_id", projectId, "by", userId);
        return get(userId, projectId);
    }

    /**
     * Experiencer tạo project cá nhân; Manager tạo project của workspace mình đang quản lý (ADR-079).
     */
    @Transactional
    public ProjectItem create(long userId, String role, ProjectRequest body) {
        if ("EXPERIENCER".equals(role)) {
            if (body.workspaceId() != null) {
                throw new ProjectException(PERSONAL_HAS_NO_WORKSPACE);
            }
            return create(userId, body);
        }
        if (!"MANAGER".equals(role)) {
            throw new ProjectException(CREATE_ROLE_NOT_ALLOWED);
        }
        Long workspaceId = body.workspaceId();
        if (workspaceId == null) {
            throw new ProjectException(WORKSPACE_REQUIRED);
        }
        if (!projects.lockActiveManagedWorkspace(userId, workspaceId)) {
            throw new ProjectException(WORKSPACE_NOT_MANAGER, workspaceId);
        }
        String name = validName(raw -> projects.existingNameInWorkspace(workspaceId, raw, 0), NAME_DUPLICATE_WORKSPACE, body.name());
        String description = validDescription(body.description());
        long vehicleId = supportedVehicle(body.vehicleId());
        long projectId = projects.insertInWorkspace(workspaceId, name, description, userId, vehicleId, Vs.now());
        AuditLog.event("project.create", "success", "project_id", projectId, "workspace_id", workspaceId, "by", userId);
        return toItem(projects.find(projectId));
    }

    private Row managed(long managerId, long workspaceId, long projectId) {
        if (!projects.lockActiveManagedWorkspace(managerId, workspaceId)) throw new ProjectException(WORKSPACE_NOT_MANAGER, workspaceId);
        Row locked = projects.lockProject(projectId);
        if (locked == null || !Long.valueOf(workspaceId).equals(locked.getLong("workspace_id")))
            throw new ProjectException(PROJECT_NOT_FOUND, projectId);
        return projects.find(projectId);
    }

    /** Số người tối đa Manager thêm vào project trong một lượt. */
    public static final int MEMBERS_PER_ADD_MAX = 100;

    /**
     * Thành viên project là danh sách phân công (ADR-082), không đổi quyền truy cập: mọi thành viên workspace vẫn truy cập mọi project
     * của workspace. Thêm hoặc gỡ gửi thông báo cho người đó (người vừa được thêm bấm vào sẽ tới trang project).
     * <p>
     * 
     * Xem project của workspace, chỉ đọc: Manager được giao (cùng dữ liệu như trang quản lý) hoặc thành viên workspace (Kỹ sư, Người duyệt) —
     * người được thêm vào project bấm thông báo để tới đây. Người ngoài workspace nhận 404 như mọi route workspace.
     */
    @Transactional
    public ProjectItem viewProject(long userId, String role, long workspaceId, long projectId) {
        return toItem(readable(userId, role, workspaceId, projectId));
    }

    /** Thành viên project; chỉ Manager nhận thêm danh sách người còn thêm được. */
    @Transactional
    public ProjectMembers viewMembers(long userId, String role, long workspaceId, long projectId) {
        readable(userId, role, workspaceId, projectId);
        return membersOf(workspaceId, projectId, "MANAGER".equals(role));
    }

    private Row readable(long userId, String role, long workspaceId, long projectId) {
        if ("MANAGER".equals(role)) return managed(userId, workspaceId, projectId);
        Row project = projects.isWorkspaceMember(workspaceId, userId) ? projects.find(projectId) : null;
        if (project == null || !Long.valueOf(workspaceId).equals(project.getLong("workspace_id")))
            throw new ProjectException(PROJECT_NOT_FOUND, projectId);
        return project;
    }

    @Transactional
    public ProjectMembers addManagedMembers(long managerId, long workspaceId, long projectId, List<Long> userIds) {
        Row project = managed(managerId, workspaceId, projectId);
        if (ARCHIVED.equals(project.str("status"))) throw new ProjectException(PROJECT_ARCHIVED, project.str("name"));
        if (userIds == null || userIds.isEmpty()) throw new ProjectException(MEMBER_IDS_REQUIRED);
        List<Long> ids = userIds.stream().filter(java.util.Objects::nonNull).distinct().sorted().toList();
        if (ids.isEmpty()) throw new ProjectException(MEMBER_IDS_REQUIRED);
        if (ids.size() > MEMBERS_PER_ADD_MAX) throw new ProjectException(MEMBER_IDS_TOO_MANY, MEMBERS_PER_ADD_MAX);
        for (long id : ids) {
            if (!projects.lockActiveWorkspaceMemberAccount(workspaceId, id)) throw new ProjectException(MEMBER_NOT_IN_WORKSPACE, id);
        }
        List<Long> added = ids.stream().filter(id -> projects.addProjectMember(projectId, workspaceId, id, managerId)).toList();
        for (long id : added) notifyMemberAdded(managerId, workspaceId, projectId, project.str("name"), id);
        AuditLog.event("project.member.add", "success", "project_id", projectId, "count", added.size(), "by", managerId);
        return membersOf(workspaceId, projectId, true);
    }

    /**
     * Giao task có project (ADR-083): người nhận phải nằm trong danh sách thành viên project; chưa có thì thêm và báo như khi Manager
     * thêm tay. Gọi trong transaction giao task, khi workspace đã khoá ghi. Project lưu trữ không nhận thêm người mới. Trả true nếu vừa thêm.
     */
    @Transactional
    public boolean ensureTaskAssigneeIsMember(long actorId, long workspaceId, long projectId, long userId) {
        Row locked = projects.lockProject(projectId);
        if (locked == null || !Long.valueOf(workspaceId).equals(locked.getLong("workspace_id")))
            throw new ProjectException(PROJECT_NOT_FOUND, projectId);
        if (projects.isProjectMember(projectId, userId)) return false;
        Row project = projects.find(projectId);
        if (ARCHIVED.equals(project.str("status"))) throw new ProjectException(PROJECT_ARCHIVED, project.str("name"));
        if (!projects.addProjectMember(projectId, workspaceId, userId, actorId)) return false;
        notifyMemberAdded(actorId, workspaceId, projectId, project.str("name"), userId);
        AuditLog.event("project.member.add", "success", "project_id", projectId, "count", 1, "by", actorId, "via", "task");
        return true;
    }

    private void notifyMemberAdded(long actorId, long workspaceId, long projectId, String projectName, long userId) {
        Row ws = projects.workspaceInfo(workspaceId);
        notifications.notify(userId, actorId, workspaceId, "MEMBER_ADDED", "Bạn được thêm vào project " + projectName,
                "Quản lý " + ws.str("manager_name") + " đã thêm bạn vào project “" + projectName + "” của workspace " + ws.str("name") + ".",
                "PROJECT", projectId);
    }

    /** Task chưa xong của một thành viên trong project (tiến độ, hạn, ngày bắt đầu), để Manager xem trước khi gỡ người đó (ADR-084). */
    @Transactional
    public List<OpenTaskItem> memberOpenTasks(long managerId, long workspaceId, long projectId, long userId) {
        managed(managerId, workspaceId, projectId);
        if (!projects.isProjectMember(projectId, userId)) throw new ProjectException(PROJECT_MEMBER_NOT_FOUND, userId);
        return openTasks(projectId, userId, false);
    }

    /**
     * Gỡ thành viên khỏi project. Task chưa xong của người đó trong project trở về chưa giao ai (ngày bắt đầu về trống, tiến độ giữ nguyên);
     * task đã DONE giữ người làm. Manager phải xác nhận đúng số task đã xem ({@code confirmedOpenTasks}); lệch số (có task mới được giao
     * từ lúc xem) thì từ chối để xem lại, không bỏ giao ngầm.
     */
    @Transactional
    public ProjectMembers removeManagedMember(long managerId, long workspaceId, long projectId, long userId, int confirmedOpenTasks) {
        Row project = managed(managerId, workspaceId, projectId);
        if (ARCHIVED.equals(project.str("status"))) throw new ProjectException(PROJECT_ARCHIVED, project.str("name"));
        if (!projects.isProjectMember(projectId, userId)) throw new ProjectException(PROJECT_MEMBER_NOT_FOUND, userId);
        int open = openTasks(projectId, userId, true).size();
        if (open != confirmedOpenTasks) throw new ProjectException(MEMBER_OPEN_TASKS_UNCONFIRMED, open);
        projects.removeProjectMember(projectId, userId);
        int unassigned = open == 0 ? 0 : projects.unassignOpenTasksOf(projectId, userId);
        // Bảng thông báo không có loại "rời project" riêng nên dùng SYSTEM (như khi bớt khỏi workspace).
        Row ws = projects.workspaceInfo(workspaceId);
        String name = project.str("name");
        notifications.notify(userId, managerId, workspaceId, "SYSTEM", "Bạn không còn trong project " + name,
                "Quản lý " + ws.str("manager_name") + " đã gỡ bạn khỏi danh sách thành viên project “" + name + "” của workspace "
                        + ws.str("name") + ". Bạn vẫn ở trong workspace và xem được project."
                        + (unassigned > 0 ? " " + unassigned + " task chưa xong của bạn trong project đã chuyển về chưa giao ai." : ""),
                "PROJECT", projectId);
        AuditLog.event("project.member.remove", "success", "project_id", projectId, "user_id", userId, "by", managerId,
                "unassigned_tasks", unassigned);
        return membersOf(workspaceId, projectId, true);
    }

    private List<OpenTaskItem> openTasks(long projectId, long userId, boolean lock) {
        return projects.openTasksOf(projectId, userId, lock).stream()
                .map(r -> new OpenTaskItem(r.lng("id"), r.str("title"), r.str("status"), r.str("priority"), (int) r.lng("progress_pct"),
                        WorkspaceTaskRepository.toDate(r.get("due_date")), r.bool("overdue"), r.ts("started_at")))
                .toList();
    }

    private ProjectMembers membersOf(long workspaceId, long projectId, boolean withCandidates) {
        return new ProjectMembers(
                projects.projectMembers(projectId).stream()
                        .map(r -> new ProjectMemberItem(r.lng("user_id"), r.str("full_name"), r.str("email"), r.str("role"),
                                r.ts("joined_at"), r.str("added_by_name")))
                        .toList(),
                !withCandidates ? List.of() : projects.memberCandidates(projectId, workspaceId).stream()
                        .map(r -> new ProjectMemberCandidate(r.lng("user_id"), r.str("full_name"), r.str("email"), r.str("role")))
                        .toList());
    }

    @Transactional
    public ProjectItem updateManaged(long managerId, long workspaceId, long projectId, ProjectRequest body) {
        Row project = managed(managerId, workspaceId, projectId);
        if (ARCHIVED.equals(project.str("status"))) throw new ProjectException(PROJECT_ARCHIVED, project.str("name"));
        String name = body.name() == null ? project.str("name")
                : validName(raw -> projects.existingNameInWorkspace(workspaceId, raw, projectId), NAME_DUPLICATE_WORKSPACE, body.name());
        String description = body.description() == null ? project.str("description") : validDescription(body.description());
        Long currentVehicle = project.getLong("carla_vehicle_model_id");
        Long vehicle = body.vehicleId() == null ? currentVehicle : Long.valueOf(supportedVehicle(body.vehicleId()));
        if (project.lng("run_count") > 0 && !Objects.equals(vehicle, currentVehicle))
            throw new ProjectException(VEHICLE_LOCKED, project.lng("run_count"), project.str("vehicle_name"));
        projects.update(projectId, name, description, vehicle, Vs.now());
        AuditLog.event("project.update", "success", "project_id", projectId, "by", managerId);
        return toItem(projects.find(projectId));
    }

    @Transactional
    public ProjectItem setManagedStatus(long managerId, long workspaceId, long projectId, boolean archive) {
        Row project = managed(managerId, workspaceId, projectId);
        if (archive && ARCHIVED.equals(project.str("status"))) throw new ProjectException(ALREADY_ARCHIVED, project.str("name"));
        if (!archive && ACTIVE.equals(project.str("status"))) throw new ProjectException(NOT_ARCHIVED, project.str("name"));
        if (archive) requireIdle(project);
        String status = archive ? ARCHIVED : ACTIVE;
        projects.setStatus(projectId, status, Vs.now());
        AuditLog.event("project.status", "success", "project_id", projectId, "status", status, "by", managerId);
        return toItem(projects.find(projectId));
    }

    public List<Long> deleteManaged(long managerId, long workspaceId, long projectId, String confirmName) {
        String storageId = cleanup.storageIdForWrite();
        List<Long> runIds = projects.deleteManaged(workspaceId, projectId, managerId, confirmName, storageId);
        List<Long> failed = new java.util.ArrayList<>();
        for (long runId : runIds) if (!cleanup.clean(runId, storageId)) failed.add(runId);
        AuditLog.event("project.delete", "success", "project_id", projectId, "runs", runIds.size(),
                "cleanup_failed", failed.size(), "by", managerId);
        return List.copyOf(failed);
    }

    public ProjectItem update(long userId, long projectId, ProjectRequest body) {
        Row project = owned(userId, projectId);
        Long currentVehicle = project.getLong("carla_vehicle_model_id");
        String name = body.name() == null ? project.str("name") : validName(userId, body.name(), projectId);
        String description = body.description() == null ? project.str("description") : validDescription(body.description());
        Long vehicleId = body.vehicleId() == null ? currentVehicle : Long.valueOf(supportedVehicle(body.vehicleId()));
        long runCount = project.lng("run_count");
        if (runCount > 0 && !Objects.equals(vehicleId, currentVehicle)) {
            throw new ProjectException(VEHICLE_LOCKED, runCount, project.str("vehicle_name"));
        }
        projects.update(projectId, name, description, vehicleId, Vs.now());
        AuditLog.event("project.update", "success", "project_id", projectId, "by", userId);
        return get(userId, projectId);
    }

    public ProjectItem archive(long userId, long projectId) {
        Row project = owned(userId, projectId);
        if (ARCHIVED.equals(project.str("status"))) {
            throw new ProjectException(ALREADY_ARCHIVED, project.str("name"));
        }
        requireIdle(project);
        return changeStatus(userId, projectId, ARCHIVED);
    }

    public ProjectItem unarchive(long userId, long projectId) {
        Row project = owned(userId, projectId);
        if (ACTIVE.equals(project.str("status"))) {
            throw new ProjectException(NOT_ARCHIVED, project.str("name"));
        }
        return changeStatus(userId, projectId, ACTIVE);
    }

    public List<Long> delete(long userId, long projectId, String confirmName) {
        Row project = owned(userId, projectId);
        String name = project.str("name");
        if (confirmName == null || !confirmName.strip().equals(name)) {
            throw new ProjectException(CONFIRM_NAME_MISMATCH, name);
        }
        requireIdle(project);
        String storageId = cleanup.storageIdForWrite();
        List<Long> runIds = projects.delete(projectId, userId, confirmName, storageId);
        List<Long> cleanupFailed = new java.util.ArrayList<>();
        for (long runId : runIds) {
            if (!cleanup.clean(runId, storageId)) cleanupFailed.add(runId);
        }
        AuditLog.event("project.delete", "success", "project_id", projectId, "runs", runIds.size(),
                "cleanup_failed", cleanupFailed.size(), "by", userId);
        return List.copyOf(cleanupFailed);
    }

    @Transactional
    public ProjectJourney adopt(long userId, long projectId, long testId, AdoptRequest body) {
        Row project = owned(userId, projectId);
        if (ARCHIVED.equals(project.str("status"))) {
            throw new ProjectException(PROJECT_ARCHIVED, project.str("name"));
        }
        String reason = body.reason() == null ? "" : body.reason().strip();
        if (reason.isEmpty()) {
            throw new ProjectException(REASON_REQUIRED);
        }
        int reasonLength = reason.codePointCount(0, reason.length());
        if (reasonLength > REASON_MAX) {
            throw new ProjectException(REASON_TOO_LONG, REASON_MAX, reasonLength);
        }
        if (!Boolean.TRUE.equals(body.confirmed())) {
            throw new ProjectException(CONFIRM_REQUIRED);
        }
        RegressionTestRow test = regressions.lockTest(projectId, testId);
        if (test == null) {
            throw new ProjectException(TEST_NOT_FOUND, testId);
        }
        if (TEST_ACTIVE.contains(test.executionStatus())) {
            throw new ProjectException(TEST_NOT_FINISHED, testId);
        }
        long baselineId = test.baselineVersionId();
        long candidateId = test.candidateVersionId();
        Map<Long, String> statusOf = regressions.lockVersionStatuses(baselineId, candidateId);
        Map<Long, Row> versions = regressions.versionsById(baselineId, candidateId);
        String baseline = Vs.versionLabel(versions.get(baselineId));
        String candidate = Vs.versionLabel(versions.get(candidateId));
        if (!test.completed() || !"PASSED".equals(test.verdict())) {
            throw new ProjectException(TEST_NOT_PASSED, candidate);
        }
        if (!"CANDIDATE".equals(statusOf.get(candidateId))) {
            throw new ProjectException(CANDIDATE_ALREADY_DECIDED, candidate);
        }
        if (!"BASELINE".equals(statusOf.get(baselineId))) {
            throw new ProjectException(BASELINE_CHANGED, baseline);
        }
        var candidates = regressions.candidateRuns(testId);
        var runIds = candidates.stream().flatMap(run -> java.util.stream.Stream.of(run.id(), run.baselineRunId())).toList();
        if (!RegressionService.evidenceComplete(test, candidates, regressions.runResults(runIds))) {
            throw new ProjectException(TEST_EVIDENCE_INCOMPLETE);
        }
        regressions.archiveVersion(baselineId);
        regressions.promoteToBaseline(candidateId);
        projects.appendVersionNote(candidateId, "Dùng làm baseline thay " + baseline + " sau kiểm chứng " + RegressionCodes.testCode(testId) + ": " + reason);
        AuditLog.event("project.adopt", "success", "project_id", projectId, "test_id", testId, "candidate_aeb_version_id", candidateId,
                "baseline_aeb_version_id", baselineId, "by", userId);
        return journeyOf(projectId);
    }

    private Row owned(long userId, long projectId) {
        Row project = projects.find(projectId);
        requireOwner(project, projectId, userId);
        return project;
    }

    private ProjectItem changeStatus(long userId, long projectId, String status) {
        projects.setStatus(projectId, status, Vs.now());
        AuditLog.event("project.status", "success", "project_id", projectId, "status", status, "by", userId);
        return get(userId, projectId);
    }

    private String validName(long userId, String raw, long projectId) {
        return validName(name -> projects.existingName(userId, name, projectId), NAME_DUPLICATE, raw);
    }

    /** Kiểm tên (không rỗng, độ dài, ký tự điều khiển) rồi hỏi {@code existing} có trùng trong phạm vi không. */
    private static String validName(java.util.function.Function<String, String> existing, ProjectError duplicate, String raw) {
        String name = raw == null ? "" : raw.strip();
        int length = name.codePointCount(0, name.length());
        if (name.isEmpty()) {
            throw new ProjectException(NAME_REQUIRED);
        }
        if (length > NAME_MAX) {
            throw new ProjectException(NAME_TOO_LONG, NAME_MAX, length);
        }
        if (name.codePoints().anyMatch(Character::isISOControl)) {
            throw new ProjectException(NAME_INVALID);
        }
        String taken = existing.apply(name);
        if (taken != null) {
            throw new ProjectException(duplicate, taken);
        }
        return name;
    }

    private static String validDescription(String raw) {
        String description = raw == null ? "" : raw.strip();
        int length = description.codePointCount(0, description.length());
        if (length > DESCRIPTION_MAX) {
            throw new ProjectException(DESCRIPTION_TOO_LONG, DESCRIPTION_MAX, length);
        }
        return description.isEmpty() ? null : description;
    }

    private long supportedVehicle(Long requested) {
        Long vehicleId = projects.supportedVehicle(requested);
        if (vehicleId == null) {
            throw new ProjectException(VEHICLE_NOT_FOUND, requested);
        }
        return vehicleId;
    }

    private static void requireIdle(Row project) {
        long work = project.lng("running_work");
        if (work > 0) {
            throw new ProjectException(PROJECT_BUSY, project.str("name"), work);
        }
    }

    private ProjectItem toItem(Row p) {
        return new ProjectItem(p.lng("id"), p.str("name"), p.str("description"), p.str("status"),
                p.getLong("carla_vehicle_model_id"), p.str("vehicle_name"), p.str("baseline_label"),
                p.getInt("family_count"), p.getInt("run_count"), p.getInt("regression_count"), p.lng("running_work") > 0,
                p.ts("created_date"), p.ts("updated_at"), p.getLong("workspace_id"), journeyOf(p.lng("id")));
    }

    private ProjectJourney journeyOf(long projectId) {
        Row summary = projects.journeySummary(projectId);
        Long baselineId = summary.getLong("baseline_id");
        List<Row> baselineRuns = baselineId == null ? List.of() : projects.latestBaselineRuns(projectId, baselineId, runs.configuredSimulator());
        JourneyCounts counts = count(summary, projects.currentVariantFamilies(projectId), baselineRuns);
        List<JourneyStep> steps = steps(counts);
        return new ProjectJourney(projectId, Math.max(1, summary.getInt("rounds")), summary.str("baseline_label"), steps, next(steps),
                counts, summary.ts("last_activity_at"));
    }

    static JourneyCounts count(Row summary, Map<Long, Long> familyOfVariant, List<Row> baselineRuns) {
        Map<Long, Integer> variantsPerFamily = new HashMap<>();
        Map<Long, Integer> completedPerFamily = new HashMap<>();
        familyOfVariant.values().forEach(family -> variantsPerFamily.merge(family, 1, Integer::sum));
        int running = 0;
        int failed = 0;
        int safe = 0;
        int nearMisses = 0;
        int collisions = 0;
        int falseActivations = 0;
        for (Row run : baselineRuns) {
            Long family = familyOfVariant.get(run.lng("scenario_version_id"));
            if (family == null) {
                continue;
            }
            String status = run.str("status");
            if (RUN_ACTIVE.contains(status)) {
                running++;
            } else if (RUN_FAILED.contains(status)) {
                failed++;
            } else if ("COMPLETED".equals(status)) {
                completedPerFamily.merge(family, 1, Integer::sum);
                if (run.bool("is_false_positive")) {
                    falseActivations++;
                }
                switch (Vs.classifyOutcome(run.bool("collision_occurred"), run.dbl("min_ttc_s"), run.dbl("min_distance_m"))) {
                    case Vs.OUTCOME_COLLISION -> collisions++;
                    case Vs.OUTCOME_NEAR_MISS -> nearMisses++;
                    default -> safe++;
                }
            }
        }
        int completed = completedPerFamily.values().stream().mapToInt(Integer::intValue).sum();
        int familiesDone = (int) variantsPerFamily.entrySet().stream()
                .filter(e -> e.getValue().equals(completedPerFamily.get(e.getKey()))).count();
        return new JourneyCounts(summary.getInt("families"), familyOfVariant.size(), completed, running, failed, familiesDone,
                variantsPerFamily.size() - familiesDone, safe, nearMisses, collisions, falseActivations, summary.getInt("datasets"),
                summary.getInt("candidates"), summary.getInt("optimizations"), summary.getInt("optimizations_running"), summary.getInt("regressions_running"),
                summary.getInt("regressions_completed"), summary.getLong("last_regression_id"), summary.str("last_verdict"));
    }

    static List<JourneyStep> steps(JourneyCounts c) {
        boolean improved = c.candidates() + c.optimizations() > 0;
        boolean laterWork = improved || c.datasets() + c.optimizationsRunning() + c.regressionsRunning() + c.regressionsCompleted() > 0;
        return List.of(
                new JourneyStep(JourneyStepKey.SCENARIO, c.variants() > 0 ? DONE : TODO),
                new JourneyStep(JourneyStepKey.BASELINE, baselineStatus(c)),
                new JourneyStep(JourneyStepKey.RESULTS, laterWork ? DONE : TODO),
                new JourneyStep(JourneyStepKey.IMPROVE, c.optimizationsRunning() > 0 ? RUNNING : improved ? DONE : TODO),
                new JourneyStep(JourneyStepKey.VERIFY, c.regressionsRunning() > 0 ? RUNNING : c.regressionsCompleted() > 0 ? DONE : TODO));
    }

    static JourneyStepKey next(List<JourneyStep> steps) {
        return steps.stream().filter(s -> s.status() != DONE).map(JourneyStep::key).findFirst().orElse(null);
    }

    private static JourneyStatus baselineStatus(JourneyCounts c) {
        if (c.baselineRunning() > 0) {
            return RUNNING;
        }
        if (c.familiesBaselineDone() > 0) {
            return DONE;
        }
        return c.baselineFailed() > 0 ? FAILED : TODO;
    }
}
