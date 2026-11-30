package com.vsos.backend.security;

import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.project.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** ADR-075: Kỹ sư / Người duyệt làm trong project cá nhân của chính mình với quyền EXPERIENCER, ngoài phạm vi đó giữ vai trò hệ thống. */
class PersonalProjectPersonaTest {

    private static final long ME = 7L;

    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final PersonalProjectPersona persona = new PersonalProjectPersona(projects);

    private static CustomUserDetails as(RoleCode code) {
        return new CustomUserDetails(User.builder()
                .id(ME).email("u@example.com").passwordHash("x").isActive(true)
                .role(Role.builder().code(code).name(code.name()).build())
                .lastName("A").firstName("B").build());
    }

    private static Row project(Long workspaceId, long owner) {
        Map<String, Object> v = new HashMap<>();
        v.put("id", 5L);
        v.put("workspace_id", workspaceId);
        v.put("created_by_user_id", owner);
        return new Row(v);
    }

    private static MockHttpServletRequest get(String path, String header) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/api/v1/vehicsim" + path);
        if (header != null) r.addHeader(ProjectScope.HEADER, header);
        return r;
    }

    @Test
    void engineerInOwnPersonalProjectActsAsExperiencer() {
        when(projects.row(5L)).thenReturn(project(null, ME));
        CustomUserDetails out = persona.apply(as(RoleCode.ENGINEER), get("/runs", "5"));
        assertThat(out.roleCode()).isEqualTo(RoleCode.EXPERIENCER);
        assertThat(VehicSimAccess.roleOf(out)).isEqualTo("EXPERIENCER");
        assertThat(VehicSimAccess.accountRoleOf(out)).isEqualTo("ENGINEER");
        assertThat(out.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_EXPERIENCER");
    }

    @Test
    void reviewerOnProjectPathActsAsExperiencer() {
        when(projects.row(5L)).thenReturn(project(null, ME));
        assertThat(persona.apply(as(RoleCode.REVIEWER), get("/projects/5/archive", null)).roleCode()).isEqualTo(RoleCode.EXPERIENCER);
    }

    @Test
    void workspaceProjectOrSomeoneElsesProjectKeepsRole() {
        when(projects.row(5L)).thenReturn(project(3L, ME));
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/runs", "5")).roleCode()).isEqualTo(RoleCode.ENGINEER);
        when(projects.row(5L)).thenReturn(project(null, 99L));
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/runs", "5")).roleCode()).isEqualTo(RoleCode.ENGINEER);
        when(projects.row(5L)).thenReturn(null);
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/runs", "5")).roleCode()).isEqualTo(RoleCode.ENGINEER);
    }

    @Test
    void nonTechnicalRoutesAndOtherRolesAreUntouched() {
        when(projects.row(5L)).thenReturn(project(null, ME));
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/workspaces/3/tasks", "5")).roleCode()).isEqualTo(RoleCode.ENGINEER);
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/projects", "5")).roleCode()).isEqualTo(RoleCode.ENGINEER);
        assertThat(persona.apply(as(RoleCode.MANAGER), get("/runs", "5")).roleCode()).isEqualTo(RoleCode.MANAGER);
        assertThat(persona.apply(as(RoleCode.ADMIN), get("/runs", "5")).roleCode()).isEqualTo(RoleCode.ADMIN);
        assertThat(persona.apply(as(RoleCode.ENGINEER), get("/runs", "abc")).roleCode()).isEqualTo(RoleCode.ENGINEER);
        verify(projects, never()).row(anyLong());
    }

    @Test
    void targetProjectParsesHeaderAndPath() {
        assertThat(PersonalProjectPersona.targetProject(get("/failures.csv", "12"))).isEqualTo(12L);
        assertThat(PersonalProjectPersona.targetProject(get("/projects/8", null))).isEqualTo(8L);
        assertThat(PersonalProjectPersona.targetProject(get("/projects/vehicle-options", "8"))).isNull();
        assertThat(PersonalProjectPersona.targetProject(get("/runsx", "8"))).isNull();
    }
}
