package com.vsos.backend.security;

import com.vsos.backend.config.SecurityConfig;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.controller.account.AccountRequestController;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.service.accountrequest.AccountRequestService;
import com.vsos.backend.service.accountrequest.AccountRequestExcelParser;
import com.vsos.backend.service.accountrequest.AccountDeliveryService;
import com.vsos.backend.service.auth.OtpService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** The endpoint surface is guarded even when clients call the API directly. */
@WebMvcTest(AccountRequestController.class)
@Import({SecurityConfig.class, VehicSimAccess.class})
class AccountRequestSecurityTest {
    private static final String MANAGER = "/api/v1/vehicsim/account-requests";
    private static final String ADMIN = "/api/v1/vehicsim/admin/account-requests";

    @TestConfiguration
    static class PropsConfig {
        @Bean VehicSimProperties vehicSimProperties() {
            return new VehicSimProperties("kinematic", "", "", "", "inline", 60, 1, "python", "worker", false, 1000, 1000);
        }
    }

    @Autowired MockMvc mvc;
    @MockitoBean AccountRequestService requests;
    @MockitoBean AccountRequestExcelParser parser;
    @MockitoBean AccountDeliveryService delivery;
    @MockitoBean OtpService otp;
    @MockitoBean ProjectAccess projects;
    @MockitoBean JwtService jwt;
    @MockitoBean UserDetailsService users;

    private static CustomUserDetails as(RoleCode role, long id) {
        return new CustomUserDetails(User.builder().id(id).email("test@example.com").isActive(true)
                .role(Role.builder().code(role).build()).build());
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "accounts.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[]{1});
    }

    private static List<MockHttpServletRequestBuilder> managerRoutes() {
        return List.of(multipart(MANAGER + "/preview").file(file()),
                multipart(MANAGER).file(file()).param("title", "Request").param("description", "description"),
                get(MANAGER), get(MANAGER + "/12"), get(MANAGER + "/12/attachment"),
                get(MANAGER + "/template"));
    }

    private static List<MockHttpServletRequestBuilder> adminRoutes() {
        return List.of(get(ADMIN), get(ADMIN + "/12"), get(ADMIN + "/12/attachment"), post(ADMIN + "/12/approve"),
                post(ADMIN + "/items/12/resend-email"),
                post(ADMIN + "/12/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Duplicate\"}"));
    }

    @Test void allRoutesRequireAuthentication() throws Exception {
        for (var route : managerRoutes()) assertThat(mvc.perform(route).andReturn().getResponse().getStatus()).isEqualTo(401);
        for (var route : adminRoutes()) assertThat(mvc.perform(route).andReturn().getResponse().getStatus()).isEqualTo(401);
        verifyNoInteractions(requests);
    }

    @Test void managerRoutesDenyEveryOtherRole() throws Exception {
        for (RoleCode role : RoleCode.values()) {
            if (role == RoleCode.MANAGER) continue;
            for (var route : managerRoutes()) {
                assertThat(mvc.perform(route.with(user(as(role, 7)))).andReturn().getResponse().getStatus())
                        .as("manager endpoint, role %s", role).isEqualTo(403);
            }
        }
        verifyNoInteractions(requests);
    }

    @Test void adminRoutesDenyEveryOtherRole() throws Exception {
        for (RoleCode role : RoleCode.values()) {
            if (role == RoleCode.ADMIN) continue;
            for (var route : adminRoutes()) {
                assertThat(mvc.perform(route.with(user(as(role, 7)))).andReturn().getResponse().getStatus())
                        .as("admin endpoint, role %s", role).isEqualTo(403);
            }
        }
        verifyNoInteractions(requests);
    }

    @Test void managerAndAdminUseServerSideActorAndAppropriateScope() throws Exception {
        when(requests.list(nullable(Long.class), anyInt(), anyInt(), nullable(String.class), nullable(String.class))).thenReturn(java.util.Map.of());
        when(requests.detail(nullable(Long.class), anyLong())).thenReturn(java.util.Map.of());
        when(requests.attachment(nullable(Long.class), anyLong())).thenReturn(new AccountRequestService.Attachment("accounts.xlsx", new byte[]{1, 2}));
        assertThat(mvc.perform(get(MANAGER).with(user(as(RoleCode.MANAGER, 7)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get(MANAGER + "/12").with(user(as(RoleCode.MANAGER, 7)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get(MANAGER + "/12/attachment").with(user(as(RoleCode.MANAGER, 7)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        verify(requests).list(7L, 0, 20, null, null);
        verify(requests).detail(7L, 12L);
        verify(requests).attachment(7L, 12L);
        assertThat(mvc.perform(get(ADMIN).with(user(as(RoleCode.ADMIN, 2)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get(ADMIN + "/12").with(user(as(RoleCode.ADMIN, 2)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get(ADMIN + "/12/attachment").with(user(as(RoleCode.ADMIN, 2)))).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post(ADMIN + "/12/reject").with(user(as(RoleCode.ADMIN, 2)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Wrong role\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post(ADMIN + "/12/approve").with(user(as(RoleCode.ADMIN, 2))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post(ADMIN + "/items/12/resend-email").with(user(as(RoleCode.ADMIN, 2))))
                .andReturn().getResponse().getStatus()).isEqualTo(202);
        verify(requests).list(null, 0, 20, null, null);
        verify(requests).detail(null, 12L);
        verify(requests).attachment(null, 12L);
        verify(requests).reject(2L, 12L, "Wrong role");
        verify(requests).approve(2L, 12L);
        verify(delivery).retry(12L);
    }

    @Test void managerPreviewAndCreateUseAuthenticatedUserAndFile() throws Exception {
        when(requests.preview(eq("accounts.xlsx"), any(byte[].class))).thenReturn(List.of());
        when(requests.create(eq(7L), eq("Request"), eq("description"), eq("accounts.xlsx"), any(byte[].class))).thenReturn(51L);
        assertThat(mvc.perform(multipart(MANAGER + "/preview").file(file()).with(user(as(RoleCode.MANAGER, 7))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(multipart(MANAGER).file(file()).param("title", "Request").param("description", "description")
                        .param("requested_by_user_id", "999").with(user(as(RoleCode.MANAGER, 7))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        verify(requests).preview(eq("accounts.xlsx"), aryEq(new byte[]{1}));
        verify(requests).create(eq(7L), eq("Request"), eq("description"), eq("accounts.xlsx"), aryEq(new byte[]{1}));
    }

    @Test void anotherManagersAttachmentReturnsNotFound() throws Exception {
        when(requests.attachment(7L, 12L)).thenThrow(new NotFoundException("yêu cầu cấp tài khoản"));
        assertThat(mvc.perform(get(MANAGER + "/12/attachment").with(user(as(RoleCode.MANAGER, 7))))
                .andReturn().getResponse().getStatus()).isEqualTo(404);
        verify(requests).attachment(7L, 12L);
    }
}
