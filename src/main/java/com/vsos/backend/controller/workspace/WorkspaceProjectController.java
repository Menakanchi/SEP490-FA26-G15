package com.vsos.backend.controller.workspace;

import com.vsos.backend.dto.project.ProjectDtos.AddProjectMembersRequest;
import com.vsos.backend.dto.project.ProjectDtos.DeleteProjectRequest;
import com.vsos.backend.dto.project.ProjectDtos.OpenTaskItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectMembers;
import com.vsos.backend.dto.project.ProjectDtos.ProjectItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectRequest;
import com.vsos.backend.dto.project.ProjectDtos.VehicleOption;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.project.ProjectService;
import com.vsos.backend.service.workspace.WorkspaceService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Project của workspace do Manager được giao quản lý; không mở các API kỹ thuật cho Manager. Thành viên workspace chỉ xem chi tiết và thành viên. */
@RestController
@RequestMapping("/api/v1/vehicsim/workspaces/{workspaceId}/projects")
@RequiredArgsConstructor
public class WorkspaceProjectController {
    private final ProjectService projects;
    private final WorkspaceService workspaces;
    private final VehicSimAccess access;

    @GetMapping("/vehicle-options")
    public List<VehicleOption> vehicles(@PathVariable long workspaceId, @AuthenticationPrincipal UserDetails user) {
        long uid = VehicSimAccess.requireMemberManager(user);
        workspaces.requireAccessible(uid, "MANAGER", workspaceId);
        return projects.vehicles();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectItem create(@PathVariable long workspaceId, @RequestBody ProjectRequest body, @AuthenticationPrincipal UserDetails user) {
        long uid = writer(user);
        return projects.create(uid, "MANAGER", new ProjectRequest(body.name(), body.description(), body.vehicleId(), workspaceId));
    }

    /** Manager hoặc thành viên workspace (chỉ đọc, ADR-082): người được thêm vào project vào đây từ thông báo. */
    @GetMapping("/{projectId}")
    public ProjectItem detail(@PathVariable long workspaceId, @PathVariable long projectId, @AuthenticationPrincipal UserDetails user) {
        long uid = VehicSimAccess.requireWorkspaceRole(user);
        return projects.viewProject(uid, VehicSimAccess.roleOf(user), workspaceId, projectId);
    }

    @GetMapping("/{projectId}/members")
    public ProjectMembers members(@PathVariable long workspaceId, @PathVariable long projectId, @AuthenticationPrincipal UserDetails user) {
        long uid = VehicSimAccess.requireWorkspaceRole(user);
        return projects.viewMembers(uid, VehicSimAccess.roleOf(user), workspaceId, projectId);
    }

    @PostMapping("/{projectId}/members")
    public ProjectMembers addMembers(@PathVariable long workspaceId, @PathVariable long projectId,
                                     @RequestBody AddProjectMembersRequest body, @AuthenticationPrincipal UserDetails user) {
        return projects.addManagedMembers(memberWriter(user), workspaceId, projectId, body.userIds());
    }

    /** Task chưa xong của một thành viên trong project: Manager xem trước khi gỡ (ADR-084). */
    @GetMapping("/{projectId}/members/{memberUserId}/open-tasks")
    public List<OpenTaskItem> memberOpenTasks(@PathVariable long workspaceId, @PathVariable long projectId, @PathVariable long memberUserId,
                                              @AuthenticationPrincipal UserDetails user) {
        return projects.memberOpenTasks(VehicSimAccess.requireMemberManager(user), workspaceId, projectId, memberUserId);
    }

    /** {@code confirm_open_tasks}: số task chưa xong Manager đã xem; các task đó trở về chưa giao ai khi gỡ. */
    @DeleteMapping("/{projectId}/members/{memberUserId}")
    public ProjectMembers removeMember(@PathVariable long workspaceId, @PathVariable long projectId, @PathVariable long memberUserId,
                                       @RequestParam(name = "confirm_open_tasks", defaultValue = "0") int confirmOpenTasks,
                                       @AuthenticationPrincipal UserDetails user) {
        return projects.removeManagedMember(memberWriter(user), workspaceId, projectId, memberUserId, confirmOpenTasks);
    }

    @PatchMapping("/{projectId}")
    public ProjectItem update(@PathVariable long workspaceId, @PathVariable long projectId,
                              @RequestBody ProjectRequest body, @AuthenticationPrincipal UserDetails user) {
        return projects.updateManaged(writer(user), workspaceId, projectId, body);
    }

    @PostMapping("/{projectId}/{action:archive|unarchive}")
    public ProjectItem status(@PathVariable long workspaceId, @PathVariable long projectId, @PathVariable String action,
                              @AuthenticationPrincipal UserDetails user) {
        return projects.setManagedStatus(writer(user), workspaceId, projectId, "archive".equals(action));
    }

    @DeleteMapping("/{projectId}")
    public ResponseEntity<?> delete(@PathVariable long workspaceId, @PathVariable long projectId,
                                    @RequestBody DeleteProjectRequest body, @AuthenticationPrincipal UserDetails user) {
        List<Long> failed = projects.deleteManaged(writer(user), workspaceId, projectId, body.confirmName());
        return failed.isEmpty() ? ResponseEntity.noContent().build()
                : ResponseEntity.ok(Map.of("deleted", true, "cleanup_failed_run_ids", failed));
    }

    /** Thêm / gỡ thành viên nhẹ hơn tạo, sửa, xóa project nên có nhóm hạn mức riêng, không ăn vào hạn mức của project. */
    private long memberWriter(UserDetails user) {
        long uid = VehicSimAccess.requireMemberManager(user);
        access.limitWrites(uid, "project_member");
        return uid;
    }

    private long writer(UserDetails user) {
        long uid = VehicSimAccess.requireMemberManager(user);
        access.limitWrites(uid, "project");
        return uid;
    }
}
