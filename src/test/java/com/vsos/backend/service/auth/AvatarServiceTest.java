package com.vsos.backend.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.user.UserRepository;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

/** Ảnh đại diện lưu trên máy chủ: chỉ nhận PNG/JPEG/WebP nhỏ, đọc lại đúng nội dung, xóa thì hết ảnh. */
class AvatarServiceTest {
    @TempDir Path directory;
    private AvatarService avatars;
    private User user;

    @BeforeEach
    void setUp() {
        UserRepository users = mock(UserRepository.class);
        VehicSimProperties props = mock(VehicSimProperties.class);
        when(props.dataRoot()).thenReturn(directory.toString());
        user = new User();
        user.setId(31L);
        user.setEmail("a@example.com");
        when(users.findByEmail("a@example.com")).thenReturn(Optional.of(user));
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        avatars = new AvatarService(users, props);
    }

    private static byte[] jpeg(int size) {
        byte[] bytes = new byte[size];
        bytes[0] = (byte) 0xFF; bytes[1] = (byte) 0xD8; bytes[2] = (byte) 0xFF;
        return bytes;
    }

    @Test
    void savedImageIsReadBackAndUrlChangesWithContent() {
        avatars.save("a@example.com", jpeg(100));
        String first = user.getAvatarUrl();
        assertThat(first).startsWith("/api/v1/avatars/31?v=");
        assertThat(avatars.read(31L)).hasValueSatisfying(image -> {
            assertThat(image.contentType()).isEqualTo("image/jpeg");
            assertThat(image.bytes()).hasSize(100);
        });
        avatars.save("a@example.com", jpeg(120));
        assertThat(user.getAvatarUrl()).isNotEqualTo(first);
    }

    @Test
    void nonImageOrOversizedUploadsAreRejected() {
        assertThatThrownBy(() -> avatars.save("a@example.com", "<svg onload=alert(1)>".getBytes())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> avatars.save("a@example.com", jpeg(AvatarService.MAX_BYTES + 1))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> avatars.save("a@example.com", new byte[0])).isInstanceOf(ResponseStatusException.class);
        assertThat(avatars.read(31L)).isEmpty();
    }

    @Test
    void removeDeletesTheFileAndClearsTheUrl() {
        avatars.save("a@example.com", jpeg(50));
        avatars.remove("a@example.com");
        assertThat(avatars.read(31L)).isEmpty();
        assertThat(user.getAvatarUrl()).isNull();
    }
}
