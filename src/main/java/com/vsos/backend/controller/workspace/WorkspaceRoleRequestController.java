package com.vsos.backend.controller.workspace;

import com.vsos.backend.dto.workspace.WorkspaceDtos.AddMemberRequest;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.workspace.WorkspaceRoleRequestService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/vehicsim")
@RequiredArgsConstructor
public class WorkspaceRoleRequestController {
    private final WorkspaceRoleRequestService requests;
    private final VehicSimAccess access;

    @PostMapping("/workspaces/{workspaceId}/role-requests")
    public Map<String, Long> request(@PathVariable long workspaceId, @Valid @RequestBody AddMemberRequest body,
                                     @AuthenticationPrincipal UserDetails user) {
        long managerId = VehicSimAccess.requireMemberManager(user);
        access.limitWrites(managerId, "workspace_member");
        return Map.of("id", requests.request(managerId, workspaceId, body.userId(), body.role()));
    }

    @GetMapping("/admin/workspace-role-requests")
    public List<Map<String, Object>> pending(@AuthenticationPrincipal UserDetails user) {
        VehicSimAccess.requireAdmin(user);
        return requests.pending();
    }

    public record Decision(@NotNull Boolean approve) {}

    @PostMapping("/admin/workspace-role-requests/{id}/decision")
    public Map<String, Long> decide(@PathVariable long id, @Valid @RequestBody Decision body,
                                    @AuthenticationPrincipal UserDetails user) {
        long adminId = VehicSimAccess.requireAdmin(user);
        access.limitWrites(adminId, "workspace_member");
        requests.decide(adminId, id, body.approve());
        return Map.of("id", id);
    }
}
