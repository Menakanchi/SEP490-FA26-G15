package com.vsos.backend.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void restrictedSessionCanOnlyUseActivationAndLogout() throws Exception {
        JwtService jwt = mock(JwtService.class);
        UserDetailsService users = mock(UserDetailsService.class);
        var account = com.vsos.backend.entity.user.User.builder().email("user@vehicsim.com")
                .isActive(true).mustChangePassword(true).build();
        var user = new CustomUserDetails(account);
        when(jwt.extractUsername("token")).thenReturn(account.getEmail());
        when(users.loadUserByUsername(account.getEmail())).thenReturn(user);
        when(jwt.isTokenValid("token", user)).thenReturn(true);
        var filter = new JwtAuthenticationFilter(jwt, users, mock(org.springframework.beans.factory.ObjectProvider.class));
        for (String path : java.util.List.of("/api/v1/vehicsim/projects", "/api/v1/auth/password/change", "/api/v1/auth/mfa/status")) {
            var req = new MockHttpServletRequest("GET", path);
            req.setServletPath(path);
            req.addHeader("Authorization", "Bearer token");
            var res = new MockHttpServletResponse();
            var chain = mock(FilterChain.class);
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(403);
            assertThat(res.getContentAsString()).contains("ACCOUNT_ACTIVATION_REQUIRED", "Vui lòng xác minh email và đổi mật khẩu");
            verifyNoInteractions(chain);
        }
        SecurityContextHolder.clearContext();
        var me = new MockHttpServletRequest("GET", "/api/v1/auth/me");
        me.setServletPath("/api/v1/auth/me");
        me.addHeader("Authorization", "Bearer token");
        var meResponse = new MockHttpServletResponse();
        var meChain = mock(FilterChain.class);
        filter.doFilter(me, meResponse, meChain);
        verify(meChain).doFilter(me, meResponse);
        SecurityContextHolder.clearContext();
        var update = new MockHttpServletRequest("PUT", "/api/v1/auth/me");
        update.setServletPath("/api/v1/auth/me");
        update.addHeader("Authorization", "Bearer token");
        var updateResponse = new MockHttpServletResponse();
        var updateChain = mock(FilterChain.class);
        filter.doFilter(update, updateResponse, updateChain);
        assertThat(updateResponse.getStatus()).isEqualTo(403);
        verifyNoInteractions(updateChain);
        for (String path : java.util.List.of("/api/v1/auth/activation/request", "/api/v1/auth/activation/complete", "/api/v1/auth/logout", "/api/v1/auth/login", "/api/v1/auth/password/forgot", "/api/v1/auth/password/reset")) {
            SecurityContextHolder.clearContext();
            var req = new MockHttpServletRequest("POST", path);
            req.setServletPath(path);
            req.addHeader("Authorization", "Bearer token");
            var res = new MockHttpServletResponse();
            var chain = mock(FilterChain.class);
            filter.doFilter(req, res, chain);
            verify(chain).doFilter(req, res);
        }
    }

    @Test void storageFailureReturns503WithoutAuthenticatingOrInvokingTheHandler() throws Exception {
        JwtService jwt = mock(JwtService.class);
        UserDetailsService users = mock(UserDetailsService.class);
        UserDetails user = mock(UserDetails.class);
        FilterChain chain = mock(FilterChain.class);
        when(jwt.extractUsername("token")).thenReturn("demo@example.invalid");
        when(users.loadUserByUsername("demo@example.invalid")).thenReturn(user);
        when(jwt.isTokenValid("token", user)).thenThrow(new IllegalStateException("storage unavailable"));
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer token");
        var response = new MockHttpServletResponse();
        new JwtAuthenticationFilter(jwt, users, mock(org.springframework.beans.factory.ObjectProvider.class)).doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(chain);
    }
}
