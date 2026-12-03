package com.vsos.backend.security;

import com.vsos.backend.config.SecurityConfig;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.controller.workspace.WorkspaceProjectController;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.service.auth.OtpService;
import com.vsos.backend.service.project.ProjectService;
import com.vsos.backend.service.workspace.WorkspaceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

@WebMvcTest(WorkspaceProjectController.class)
@Import({SecurityConfig.class, VehicSimAccess.class})
class WorkspaceProjectSecurityTest {
    private static final String BASE = "/api/v1/vehicsim/workspaces/6/projects";
    @TestConfiguration static class Props {
        @Bean VehicSimProperties props() { return new VehicSimProperties("kinematic", "", "", "", "inline", 60, 1, "python", "worker", false, 1000, 1000); }
    }
    @Autowired MockMvc mvc;
    @MockitoBean ProjectService projects;
    @MockitoBean WorkspaceService workspaces;
    @MockitoBean ProjectAccess projectAccess;
    @MockitoBean OtpService otp;
    @MockitoBean JwtService jwt;
    @MockitoBean UserDetailsService userDetails;

    private static CustomUserDetails as(RoleCode code) {
        return new CustomUserDetails(User.builder().id(7L).email("demo@example.invalid").passwordHash("x").isActive(true)
                .role(Role.builder().code(code).name(code.name()).build()).lastName("A").firstName("B").build());
    }
    private static List<MockHttpServletRequestBuilder> routes() {
        return List.of(
                request(HttpMethod.GET, BASE + "/vehicle-options"),
                request(HttpMethod.POST, BASE).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Demo\"}"),
                request(HttpMethod.GET, BASE + "/9"),
                request(HttpMethod.PATCH, BASE + "/9").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"New\"}"),
                request(HttpMethod.POST, BASE + "/9/archive"),
                request(HttpMethod.POST, BASE + "/9/unarchive"),
                request(HttpMethod.GET, BASE + "/9/members"),
                request(HttpMethod.POST, BASE + "/9/members").contentType(MediaType.APPLICATION_JSON).content("{\"user_ids\":[4]}"),
                request(HttpMethod.GET, BASE + "/9/members/4/open-tasks"),
                request(HttpMethod.DELETE, BASE + "/9/members/4?confirm_open_tasks=2"),
                request(HttpMethod.DELETE, BASE + "/9").contentType(MediaType.APPLICATION_JSON).content("{\"confirm_name\":\"Demo\"}"));
    }
    /** Thành công của Manager: tạo project 201, xóa project 204, các route còn lại (kể cả xóa thành viên) 200. */
    private static int managerStatus(MockHttpServletRequestBuilder route) {
        var built = route.buildRequest(new org.springframework.mock.web.MockServletContext());
        if (built.getMethod().equals("POST") && built.getRequestURI().equals(BASE)) return 201;
        if (built.getMethod().equals("DELETE") && built.getRequestURI().equals(BASE + "/9")) return 204;
        return 200;
    }
    /** Chỉ hai route đọc (chi tiết, thành viên) mở cho Kỹ sư / Người duyệt của workspace; mọi route còn lại chỉ Manager. */
    private static boolean readOnlyRoute(MockHttpServletRequestBuilder route) {
        var built = route.buildRequest(new org.springframework.mock.web.MockServletContext());
        return built.getMethod().equals("GET")
                && (built.getRequestURI().equals(BASE + "/9") || built.getRequestURI().equals(BASE + "/9/members"));
    }
    @Test void managerManagesAndWorkspaceMembersOnlyReadProjectDetails() throws Exception {
        for (RoleCode code : RoleCode.values()) for (var route : routes()) {
            int status = mvc.perform(route.with(user(as(code)))).andReturn().getResponse().getStatus();
            boolean allowed = code == RoleCode.MANAGER
                    || (readOnlyRoute(route) && (code == RoleCode.ENGINEER || code == RoleCode.REVIEWER));
            assertThat(status).as("%s %s", code, route).isEqualTo(allowed ? managerStatus(route) : 403);
        }
        for (var route : routes()) assertThat(mvc.perform(route).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
