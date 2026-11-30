package com.vsos.backend.security;

import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.NonNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;
    /** ADR-075; vắng trong các test slice chỉ nạp tầng web (không có repository) thì bỏ qua. */
    private final ObjectProvider<PersonalProjectPersona> personalProjectPersona;

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        final String authHeader = request.getHeader("Authorization");
        final String jwt;
        final String userEmail;

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        jwt = authHeader.substring(7);
        try {
            userEmail = jwtService.extractUsername(jwt);
            if (userEmail != null && SecurityContextHolder.getContext().getAuthentication() == null) {
                UserDetails userDetails = this.userDetailsService.loadUserByUsername(userEmail);
                if (jwtService.isTokenValid(jwt, userDetails)) {
                    if (userDetails instanceof CustomUserDetails restricted
                            && Boolean.TRUE.equals(restricted.getUser().getMustChangePassword())
                            && !activationRoute(request)) {
                        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                        response.setContentType("application/json;charset=UTF-8");
                        response.getWriter().write("{\"code\":\"ACCOUNT_ACTIVATION_REQUIRED\",\"detail\":\"Vui lòng xác minh email và đổi mật khẩu trước khi sử dụng.\"}");
                        return;
                    }
                    // ADR-075: trong project cá nhân của chính mình, Kỹ sư / Người duyệt hành động như EXPERIENCER.
                    PersonalProjectPersona persona = personalProjectPersona.getIfAvailable();
                    if (persona != null && userDetails instanceof CustomUserDetails custom) {
                        userDetails = persona.apply(custom, request);
                    }
                    UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                            userDetails,
                            null,
                            userDetails.getAuthorities()
                    );
                    authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authToken);
                }
            }
        } catch (JwtException | IllegalArgumentException e) {
            // Token sai, hết hạn hoặc không đọc được: bỏ qua, request vẫn chưa đăng nhập (-> 401 ở lớp bảo mật).
            log.debug("JWT bị từ chối: {}", e.getMessage());
        } catch (RuntimeException e) {
            // Không biến lỗi DB thành 401: frontend sẽ xóa phiên dù token chưa bị thu hồi.
            log.warn("Lỗi khi xác thực JWT: {}", e.toString());
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"detail\":\"Không thể kiểm tra phiên đăng nhập. Vui lòng thử lại.\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }
    private static boolean activationRoute(HttpServletRequest request) {
        if ("GET".equals(request.getMethod()) && "/api/v1/auth/me".equals(request.getServletPath())) return true;
        if (!"POST".equals(request.getMethod())) return false;
        String path = request.getServletPath();
        return "/api/v1/auth/activation/request".equals(path)
                || "/api/v1/auth/activation/complete".equals(path)
                || "/api/v1/auth/logout".equals(path)
                || "/api/v1/auth/login".equals(path)
                || "/api/v1/auth/password/forgot".equals(path)
                || "/api/v1/auth/password/reset".equals(path);
    }
}
