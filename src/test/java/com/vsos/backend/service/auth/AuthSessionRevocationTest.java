package com.vsos.backend.service.auth;

import com.vsos.backend.config.AuthProperties;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.user.RoleRepository;
import com.vsos.backend.repository.user.UserRepository;
import com.vsos.backend.security.JwtService;
import com.vsos.backend.security.LegacyAwarePasswordEncoder;
import com.vsos.backend.security.SessionRevokedEvent;
import com.vsos.backend.service.common.MailService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Thu hồi phiên phải báo cho nơi giữ kênh sống lâu (chat SSE): kênh chỉ kiểm token lúc nối, nên đăng xuất và đổi mật khẩu phải phát
 * {@link SessionRevokedEvent}; yêu cầu thất bại thì không phát để không đóng kênh của phiên còn hợp lệ.
 */
class AuthSessionRevocationTest {

    private static final AuthProperties PROPS = new AuthProperties(60, 600, 5, 60, 5, 10, 20, 10, 900, "otp", "");

    private UserRepository users;
    private JwtService jwt;
    private LegacyAwarePasswordEncoder encoder;
    private ApplicationEventPublisher events;
    private AuthService auth;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        jwt = mock(JwtService.class);
        encoder = mock(LegacyAwarePasswordEncoder.class);
        events = mock(ApplicationEventPublisher.class);
        auth = new AuthService(users, mock(RoleRepository.class), encoder, jwt, mock(OtpService.class), mock(MailService.class), PROPS,
                mock(MfaService.class), mock(EntityManager.class), events);
        ReflectionTestUtils.setField(auth, "appEnv", "development");
    }

    private static User account() {
        return User.builder().id(42L).email("real@example.com").passwordHash("stored").isActive(true).authVersion(3L)
                .role(Role.builder().code(RoleCode.ENGINEER).name("x").build()).lastName("A").firstName("B").build();
    }

    @Test
    void logoutRevokesTheTokenThenClosesTheAccountsLongLivedStreams() {
        when(jwt.extractUsername("token")).thenReturn("real@example.com");
        when(users.findByEmail("real@example.com")).thenReturn(Optional.of(account()));

        auth.logout("token");

        var order = inOrder(jwt, events);
        order.verify(jwt).revoke("token");
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        order.verify(events).publishEvent(event.capture());
        assertThat(event.getValue()).isEqualTo(new SessionRevokedEvent(42L));
    }

    @Test
    void logoutWithATokenThatCannotBeVerifiedPublishesNothing() {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("Invalid token type")).when(jwt).revoke("forged");

        assertThatThrownBy(() -> auth.logout("forged")).isInstanceOf(IllegalArgumentException.class);

        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void changingThePasswordClosesStreamsOpenedWithTheOldToken() {
        User user = account();
        when(users.findLockedByEmail("real@example.com")).thenReturn(Optional.of(user));
        when(encoder.matches(anyString(), anyString())).thenReturn(true);
        when(encoder.encode(anyString())).thenReturn("new-hash");
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        when(jwt.generateToken(any())).thenReturn("new-token");

        auth.changePassword("real@example.com", "old-password", "new-password-1", 3L);

        verify(events).publishEvent(new SessionRevokedEvent(42L));
    }

    @Test
    void aRejectedPasswordChangePublishesNothing() {
        User user = account();
        when(users.findLockedByEmail("real@example.com")).thenReturn(Optional.of(user));
        when(encoder.matches(anyString(), anyString())).thenReturn(false);

        assertThatThrownBy(() -> auth.changePassword("real@example.com", "wrong", "new-password-1", 3L))
                .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

        verify(events, never()).publishEvent(any(Object.class));
    }
}