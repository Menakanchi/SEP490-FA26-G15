package com.vsos.backend.service.auth;

import com.vsos.backend.config.AuthProperties;
import com.vsos.backend.dto.auth.LoginRequest;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.user.RoleRepository;
import com.vsos.backend.repository.user.UserRepository;
import com.vsos.backend.security.JwtService;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.service.common.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Migration 031: đăng nhập bằng email hoặc tên tài khoản; người dùng tự đặt tên tài khoản ở Hồ sơ. */
class AuthUsernameTest {

    private static final AuthProperties PROPS = new AuthProperties(60, 600, 5, 60, 5, 10, 20, 10, 900, "otp", "");

    private UserRepository users;
    private OtpService otpService;
    private LegacyAwarePasswordEncoder encoder;
    private AuthService auth;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        otpService = mock(OtpService.class);
        encoder = mock(LegacyAwarePasswordEncoder.class);
        when(encoder.dummyHash()).thenReturn("dummy");
        when(otpService.reserveLogin(anyString(), anyInt())).thenReturn("attempt");
        when(users.save(any())).thenAnswer(i -> i.getArgument(0));
        auth = new AuthService(users, mock(RoleRepository.class), encoder, mock(JwtService.class), otpService, mock(MailService.class), PROPS,
                mock(MfaService.class), mock(jakarta.persistence.EntityManager.class), mock(org.springframework.context.ApplicationEventPublisher.class));
    }

    private static User account() {
        return User.builder().id(1L).email("eng@example.com").passwordHash("stored").isActive(true)
                .role(Role.builder().code(RoleCode.ENGINEER).name("x").build()).lastName("A").firstName("B").build();
    }

    @Test
    void usernameResolvesToTheAccountEmailBeforeTheLoginLimitAndPasswordCheck() {
        when(users.findByUsername("ky.su")).thenReturn(Optional.of(account()));
        when(users.findLockedByEmail("eng@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> auth.login(new LoginRequest(" Ky.Su ", "wrong", null), "1.1.1.1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
        // Cùng một bộ đếm với đăng nhập bằng email: xen kẽ hai cách nhập không nhân đôi số lần thử.
        verify(otpService).reserveLogin(eq("eng@example.com"), anyInt());
        verify(users).findLockedByEmail("eng@example.com");
    }

    @Test
    void emailLoginSkipsUsernameLookupAndUnknownUsernameIsJustBadCredentials() {
        assertThat(auth.loginEmail(" Eng@Example.com ")).isEqualTo("eng@example.com");
        verify(users, never()).findByUsername(anyString());

        when(users.findByUsername("khong.co")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> auth.login(new LoginRequest("khong.co", "x", null), "1.1.1.1"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void profileSetsNormalizedUsernameRejectsBadOrTakenOnesAndCanClearIt() {
        User user = account();
        when(users.findByEmail("eng@example.com")).thenReturn(Optional.of(user));

        assertThat(auth.updateProfile("eng@example.com", "A B", " Ky_Su.01 ").getUsername()).isEqualTo("ky_su.01");

        for (String bad : new String[]{"ab", "has space", "a@b", ".dot", "dot.", "a..b", "Ký.sư", "x".repeat(31)}) {
            assertThatThrownBy(() -> auth.updateProfile("eng@example.com", "A B", bad))
                    .as(bad).isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        }
        when(users.existsByUsernameAndIdNot("trung", 1L)).thenReturn(true);
        assertThatThrownBy(() -> auth.updateProfile("eng@example.com", "A B", "trung"))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

        assertThat(auth.updateProfile("eng@example.com", "A B", null).getUsername()).isEqualTo("ky_su.01");   // null = giữ nguyên
        assertThat(auth.updateProfile("eng@example.com", "A B", "  ").getUsername()).isNull();               // rỗng = bỏ
    }
}
