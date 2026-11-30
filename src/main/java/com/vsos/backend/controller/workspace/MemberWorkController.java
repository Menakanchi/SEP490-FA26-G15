package com.vsos.backend.controller.workspace;

import com.vsos.backend.config.OpenApiConfig;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MyTaskItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.MyWork;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ReportItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ReportSubmitRequest;
import com.vsos.backend.dto.workspace.WorkspaceDtos.TaskProgressRequest;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.workspace.MemberWorkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP của "Nhiệm vụ & báo cáo" ({@code /api/v1/vehicsim/my/...}): xem task được giao, cập nhật tiến độ, nộp báo cáo. Role MANAGER /
 * ENGINEER / REVIEWER ({@link VehicSimAccess#requireWorkspaceRole}); chỉ người được giao sửa tiến độ, chỉ thành viên workspace nộp báo
 * cáo vào project của workspace đó, Manager nhận thông báo. Nghiệp vụ ở {@link MemberWorkService}.
 */
@RestController
@RequestMapping("/api/v1/vehicsim/my")
@RequiredArgsConstructor
@Tag(name = "VehicSim · Việc của tôi", description = "Engineer / Reviewer xem task được giao, cập nhật tiến độ, nộp báo cáo công việc")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class MemberWorkController {

    private final MemberWorkService work;
    private final VehicSimAccess access;

    @Operation(summary = "Task được giao, báo cáo đã nộp và project nộp được báo cáo của tôi")
    @GetMapping("/work")
    public MyWork myWork(@AuthenticationPrincipal UserDetails user) {
        return work.myWork(VehicSimAccess.requireWorkspaceRole(user));
    }

    @Operation(summary = "Cập nhật trạng thái (TODO / IN_PROGRESS / REVIEW) và tiến độ task được giao cho tôi")
    @PutMapping("/tasks/{taskId}/progress")
    public MyTaskItem updateProgress(@PathVariable long taskId, @Valid @RequestBody TaskProgressRequest body,
                                     @AuthenticationPrincipal UserDetails user) {
        long uid = VehicSimAccess.requireWorkspaceRole(user);
        access.limitWrites(uid, "workspace_task");
        return work.updateProgress(uid, taskId, body);
    }

    @Operation(summary = "Nộp báo cáo công việc cho một project trong workspace của tôi")
    @PostMapping(path = "/reports", consumes = org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ReportItem> submitReport(@Valid @RequestBody ReportSubmitRequest body, @AuthenticationPrincipal UserDetails user) {
        long uid = VehicSimAccess.requireWorkspaceRole(user);
        access.limitWrites(uid, "workspace_report");
        return ResponseEntity.status(HttpStatus.CREATED).body(work.submitReport(uid, body));
    }

    @PostMapping(path = "/reports", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ReportItem> submitReportMultipart(
            @org.springframework.web.bind.annotation.RequestParam("project_id") Long projectId,
            @org.springframework.web.bind.annotation.RequestParam(name = "task_id", required = false) Long taskId,
            @org.springframework.web.bind.annotation.RequestParam("title") String title,
            @org.springframework.web.bind.annotation.RequestParam("content") String content,
            @org.springframework.web.bind.annotation.RequestParam(name = "attachment_url", required = false) String attachmentUrl,
            @org.springframework.web.bind.annotation.RequestParam(name = "file", required = false) org.springframework.web.multipart.MultipartFile file,
            @AuthenticationPrincipal UserDetails user) throws java.io.IOException {
        long uid = VehicSimAccess.requireWorkspaceRole(user);
        access.limitWrites(uid, "workspace_report");
        if (title.length() > 255 || content.length() > 10000 || (attachmentUrl != null && attachmentUrl.length() > 1024)) {
            throw new com.vsos.backend.common.Vs.InvalidRequestException("Tiêu đề, nội dung hoặc đường dẫn vượt quá độ dài cho phép");
        }
        var body = new ReportSubmitRequest(projectId, taskId, title, content, attachmentUrl);
        if (file == null) return ResponseEntity.status(HttpStatus.CREATED).body(work.submitReport(uid, body));
        if (file.getSize() > com.vsos.backend.service.workspace.WorkspaceService.MAX_ATTACHMENT_BYTES) {
            throw new com.vsos.backend.common.Vs.InvalidRequestException("File tối đa 5 MB");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(work.submitReportWithFile(uid, body, file.getOriginalFilename(), file.getBytes()));
    }
}
