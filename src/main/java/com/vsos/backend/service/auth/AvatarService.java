package com.vsos.backend.service.auth;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.dto.auth.UserDto;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.user.UserRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ảnh mới lưu cùng transaction MySQL; ảnh cũ trên máy chủ vẫn được đọc để giữ tương thích.
 * {@code users.avatar_url} giữ đường dẫn tương đối kèm mã băm nội dung để trình duyệt tải lại khi ảnh đổi.
 * Chỉ chính chủ, ADMIN và người cùng workspace (thành viên hoặc Manager của workspace) được xem ảnh của nhau.
 */
@Service
public class AvatarService {
    public static final int MAX_BYTES = 300 * 1024;

    private final UserRepository users;
    private final Db db;
    private final Path root;

    public AvatarService(UserRepository users, Db db, VehicSimProperties props) {
        this.users = users;
        this.db = db;
        this.root = Path.of(props.dataRoot()).resolve("avatars");
    }

    /** Ảnh đã đọc: byte + kiểu nội dung suy từ chữ ký file, không tin Content-Type do client gửi. */
    public record Image(byte[] bytes, String contentType, String etag) { }

    @Transactional
    public UserDto save(String email, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chưa có ảnh.");
        if (bytes.length > MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Ảnh tối đa 300 KB.");
        if (contentType(bytes) == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chỉ nhận ảnh PNG, JPEG hoặc WebP.");
        User user = requireLockedUser(email);
        db.update("INSERT INTO user_avatars(user_id, image_bytes) VALUES (?, ?) ON DUPLICATE KEY UPDATE image_bytes = VALUES(image_bytes)", user.getId(), bytes);
        user.setAvatarUrl("/api/v1/avatars/" + user.getId() + "?v=" + digest(bytes));
        return UserDto.fromEntity(users.save(user));
    }

    @Transactional
    public UserDto remove(String email) {
        User user = requireLockedUser(email);
        db.update("DELETE FROM user_avatars WHERE user_id = ?", user.getId());
        user.setAvatarUrl(null);
        return UserDto.fromEntity(users.save(user));
    }

    /** Người xem được ảnh của {@code targetId} nếu là chính họ, là ADMIN, hoặc chung ít nhất một workspace (thành viên hay Manager). */
    @Transactional(readOnly = true)
    public boolean canView(String viewerEmail, long targetId) {
        User viewer = users.findByEmail(viewerEmail).orElse(null);
        if (viewer == null) return false;
        if (viewer.getId() == targetId) return true;
        if (viewer.getRole() != null && viewer.getRole().getCode() == RoleCode.ADMIN) return true;
        return db.first("""
                SELECT 1 AS x
                  FROM (SELECT workspace_id, user_id FROM workspace_members
                        UNION SELECT id AS workspace_id, manager_id AS user_id FROM workspaces) a
                  JOIN (SELECT workspace_id, user_id FROM workspace_members
                        UNION SELECT id AS workspace_id, manager_id AS user_id FROM workspaces) b ON b.workspace_id = a.workspace_id
                 WHERE a.user_id = ? AND b.user_id = ? LIMIT 1
                """, viewer.getId(), targetId) != null;
    }

    public Optional<Image> read(long userId) {
        Row row = db.first("SELECT u.avatar_url, a.image_bytes FROM users u LEFT JOIN user_avatars a ON a.user_id = u.id WHERE u.id = ?", userId);
        if (row == null || row.isNull("avatar_url")) return Optional.empty();
        try {
            byte[] bytes = (byte[]) row.get("image_bytes");
            if (bytes == null) {
                Path file = file(userId);
                if (!Files.isRegularFile(file)) return Optional.empty();
                bytes = Files.readAllBytes(file);
            }
            String type = contentType(bytes);
            return type == null ? Optional.empty() : Optional.of(new Image(bytes, type, "\"" + digest(bytes) + "\""));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private Path file(long userId) {
        return root.resolve(Long.toString(userId));
    }

    private User requireLockedUser(String email) {
        return users.findLockedByEmail(email).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Phiên đăng nhập không hợp lệ."));
    }

    static String contentType(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 16);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
