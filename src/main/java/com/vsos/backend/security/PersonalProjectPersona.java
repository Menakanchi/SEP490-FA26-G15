package com.vsos.backend.security;

import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.project.ProjectRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ADR-075: Kỹ sư / Người duyệt (thường là Experiencer đã được thêm vào workspace) vẫn làm tiếp project cá nhân do chính mình tạo
 * với đúng quyền của EXPERIENCER. Chỉ áp cho request kỹ thuật gắn với project đó — header {@link ProjectScope#HEADER} trên các route
 * kỹ thuật, hoặc {@code /projects/{id}/...} — và chỉ khi project không thuộc workspace và do người này tạo. Route workspace,
 * thông báo, tài khoản và danh sách / tạo project giữ vai trò hệ thống.
 */
@Component
public class PersonalProjectPersona {

    private static final String API = "/api/v1/vehicsim";
    /** Route kỹ thuật chọn project bằng header (cùng danh sách kỹ thuật ở SecurityConfig). */
    private static final List<String> HEADER_SCOPED = List.of(
            "/scenario-categories", "/scenarios", "/context", "/families", "/variants", "/runs", "/carla", "/telemetry",
            "/vehicles", "/failures", "/analysis", "/aeb", "/optimizations", "/regression", "/recommendations", "/decisions");
    private static final Pattern PROJECT_PATH = Pattern.compile("^/projects/([0-9]+)(?:/.*)?$");

    private final ProjectRepository projects;

    public PersonalProjectPersona(ProjectRepository projects) {
        this.projects = projects;
    }

    /** Trả bản sao đóng vai EXPERIENCER nếu request thuộc project cá nhân của chính người này; không thì trả nguyên. */
    public CustomUserDetails apply(CustomUserDetails user, HttpServletRequest request) {
        RoleCode role = user.roleCode();
        if (role != RoleCode.ENGINEER && role != RoleCode.REVIEWER) return user;
        Long projectId = targetProject(request);
        if (projectId == null) return user;
        Row project = projects.row(projectId);
        boolean own = project != null && project.isNull("workspace_id")
                && user.getUser().getId() != null && user.getUser().getId().equals(project.getLong("created_by_user_id"));
        return own ? user.asPersonalProjectOwner() : user;
    }

    static Long targetProject(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!path.startsWith(API + "/")) return null;
        String rest = path.substring(API.length());
        Matcher m = PROJECT_PATH.matcher(rest);
        if (m.matches()) return parse(m.group(1));
        boolean scoped = HEADER_SCOPED.stream().anyMatch(prefix -> rest.equals(prefix) || rest.startsWith(prefix + "/") || rest.startsWith(prefix + "."));
        return scoped ? parse(request.getHeader(ProjectScope.HEADER)) : null;
    }

    private static Long parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            long id = Long.parseLong(raw.strip());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
