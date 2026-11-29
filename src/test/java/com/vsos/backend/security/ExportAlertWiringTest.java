package com.vsos.backend.security;

import com.vsos.backend.config.SecurityConfig;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ExportAlertWiringTest.Endpoint.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, ExportAlertWiringTest.Endpoint.class})
class ExportAlertWiringTest {
    @RestController static class Endpoint {
        @GetMapping("/api/v1/vehicsim/runs/42/bundle")
        String export(HttpServletRequest request) {
            request.setAttribute(ExportAuditFilter.VERIFIED_PROJECT, 5L);
            return "demo";
        }
    }
    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwt;
    @MockitoBean UserDetailsService users;
    @MockitoBean ExportAlertService alerts;

    @Test void securityChainConnectsExportsToAdvisoryService() throws Exception {
        var principal = new CustomUserDetails(User.builder().id(77L).email("demo@example.invalid").passwordHash("unused")
                .role(Role.builder().code(RoleCode.ENGINEER).name("Engineer").build()).build());
        mvc.perform(get("/api/v1/vehicsim/runs/42/bundle").with(user(principal))).andExpect(status().isOk());
        verify(alerts).observe(77L, 5L, "run_bundle", "42", 200);
    }
}
