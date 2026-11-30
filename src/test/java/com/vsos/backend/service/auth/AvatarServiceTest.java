package com.vsos.backend.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.common.Json;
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
    private Db db;
    private UserRepository users;
    private byte[] stored;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        db = mock(Db.class);
        VehicSimProperties props = mock(VehicSimProperties.class);
        when(props.dataRoot()).thenReturn(directory.toString());
        user = new User();
        user.setId(31L);
        user.setEmail("a@example.com");
        when(users.findByEmail("a@example.com")).thenReturn(Optional.of(user));
        when(users.findLockedByEmail("a@example.com")).thenReturn(Optional.of(user));
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        doAnswer(call -> {
            String sql = call.getArgument(0);
            if (sql.startsWith("INSERT INTO user_avatars")) stored = call.getArgument(2);
            if (sql.startsWith("DELETE FROM user_avatars")) stored = null;
            return 1;
        }).when(db).update(any(String.class), any(Object[].class));
        when(db.first(org.mockito.ArgumentMatchers.startsWith("SELECT u.avatar_url"), any(Object[].class)))
                .thenAnswer(call -> new Row(Json.obj("avatar_url", user.getAvatarUrl(), "image_bytes", stored)));
        avatars = new AvatarService(users, db, props);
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

    private User other(long id, RoleCode role) {
        User u = new User();
        u.setId(id);
        u.setEmail("u" + id + "@example.com");
        if (role != null) {
            com.vsos.backend.entity.user.Role r = new com.vsos.backend.entity.user.Role();
            r.setCode(role);
            u.setRole(r);
        }
        when(users.findByEmail(u.getEmail())).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void ownerAndAdminCanViewWithoutAWorkspaceQuery() {
        assertThat(avatars.canView("a@example.com", 31L)).isTrue();
        User admin = other(1L, RoleCode.ADMIN);
        assertThat(avatars.canView(admin.getEmail(), 31L)).isTrue();
    }

    @Test
    void otherUsersNeedASharedWorkspace() {
        User peer = other(2L, null);
        when(db.first(org.mockito.ArgumentMatchers.anyString(), any(Object[].class))).thenReturn(null);
        assertThat(avatars.canView(peer.getEmail(), 31L)).isFalse();
        when(db.first(org.mockito.ArgumentMatchers.anyString(), any(Object[].class))).thenReturn(new Row(Json.obj("x", 1L)));
        assertThat(avatars.canView(peer.getEmail(), 31L)).isTrue();
        assertThat(avatars.canView("nobody@example.com", 31L)).isFalse();
    }
}
