package com.vsos.backend.config;

import com.vsos.backend.security.JwtAuthenticationFilter;
import com.vsos.backend.security.ExportAuditFilter;
import com.vsos.backend.security.ExportAlertService;
import org.springframework.beans.factory.ObjectProvider;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.security.ProjectScope;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String[] API_DOC_PATHS = {"/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**"};

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final UserDetailsService userDetailsService;
    private final ObjectProvider<ExportAlertService> exportAlerts;

    /** Origin của frontend được gọi API; không dùng "*" (xem {@code app.cors.allowed-origins}). */
    @Value("${app.cors.allowed-origins:http://localhost:3000,http://127.0.0.1:3000}")
    private List<String> allowedOrigins;

    @Value("${app.env:development}")
    private String appEnv;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // Swagger UI / OpenAPI chỉ mở ngoài production: ở production chúng bị chặn hẳn, không lộ bề mặt API.
        boolean production = "production".equalsIgnoreCase(appEnv);
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((req, res, e) -> writeJson(res, 401, "Chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"))
                        .accessDeniedHandler((req, res, e) -> writeJson(res, 403, "Bạn không có quyền thực hiện thao tác này")))
                .authorizeHttpRequests(auth -> auth
                        // Lượt ASYNC chỉ tiếp tục request đã qua kiểm quyền ở lượt REQUEST (kênh chat SSE kết thúc / hết hạn);
                        // bộ lọc JWT không chạy lại ở lượt này nên không được chặn nó thành 401/403 trên response đã gửi dở.
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/api/v1/vehicsim/admin/**").hasRole("ADMIN")
                        // Danh mục phương tiện và chi tiết cấu hình là chỉ đọc cho Manager.
                        .requestMatchers(HttpMethod.GET, "/api/v1/vehicsim/vehicles", "/api/v1/vehicsim/vehicles/*").authenticated()
                        // Quản lý workspace không truy cập các chức năng kỹ thuật, kể cả gọi API trực tiếp.
                        // Các API thông báo và quản lý workspace vẫn theo luật riêng của chúng.
                        .requestMatchers(
                                "/api/v1/vehicsim/scenario-categories", "/api/v1/vehicsim/scenarios/**",
                                "/api/v1/vehicsim/context", "/api/v1/vehicsim/projects/**",
                                "/api/v1/vehicsim/families/**", "/api/v1/vehicsim/variants/**",
                                "/api/v1/vehicsim/runs/**", "/api/v1/vehicsim/carla/**",
                                "/api/v1/vehicsim/telemetry/**", "/api/v1/vehicsim/vehicles/**",
                                "/api/v1/vehicsim/failures", "/api/v1/vehicsim/failures.csv",
                                "/api/v1/vehicsim/analysis/**", "/api/v1/vehicsim/aeb/**",
                                "/api/v1/vehicsim/optimizations/**", "/api/v1/vehicsim/regression/**",
                                "/api/v1/vehicsim/recommendations/**", "/api/v1/vehicsim/decisions/**"
                        ).hasAnyRole("ADMIN", "ENGINEER", "EXPERIENCER", "REVIEWER")
                        // Phải đứng trước /api/v1/auth/** (permitAll) để hai route này đòi đăng nhập.
                        .requestMatchers("/api/v1/auth/me", "/api/v1/auth/password/change", "/api/v1/auth/logout", "/api/v1/auth/mfa/**", "/api/v1/auth/me/**").authenticated()
                        .requestMatchers(API_DOC_PATHS).access((authentication, context) ->
                                new org.springframework.security.authorization.AuthorizationDecision(!production))
                        .requestMatchers(
                                "/",
                                "/api/v1/auth/**",
                                "/api/v1/avatars/*",
                                "/api/health",
                                "/health",
                                "/error"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationProvider(authenticationProvider())
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new ExportAuditFilter(exportAlerts.getIfAvailable()), JwtAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    /** BCrypt cho hash mới, vẫn kiểm được hash PBKDF2 cũ của backend Python. */
    @Bean
    public LegacyAwarePasswordEncoder passwordEncoder() {
        return new LegacyAwarePasswordEncoder();
    }

    private static void writeJson(HttpServletResponse res, int status, String detail) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"detail\":\"" + detail + "\"}");
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins.stream().map(String::trim).filter(o -> !o.isEmpty()).toList());
        configuration.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-Requested-With", "Accept", ProjectScope.HEADER));
        // Token đi bằng header Authorization, không bằng cookie nên không cần cho phép credentials.
        configuration.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
