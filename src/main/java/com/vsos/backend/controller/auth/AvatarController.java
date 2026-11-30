package com.vsos.backend.controller.auth;

import com.vsos.backend.dto.auth.UserDto;
import com.vsos.backend.service.auth.AvatarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Avatar", description = "Ảnh đại diện lưu trên máy chủ")
public class AvatarController {
    private final AvatarService avatars;

    @Operation(summary = "Đổi ảnh đại diện của tôi", description = "Body là byte ảnh PNG/JPEG/WebP, tối đa 300 KB.")
    @PutMapping(value = "/auth/me/avatar", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<UserDto> upload(@RequestBody byte[] body, @AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(avatars.save(user.getUsername(), body));
    }

    @Operation(summary = "Xóa ảnh đại diện của tôi")
    @DeleteMapping("/auth/me/avatar")
    public ResponseEntity<UserDto> remove(@AuthenticationPrincipal UserDetails user) {
        return ResponseEntity.ok(avatars.remove(user.getUsername()));
    }

    /** Công khai để thẻ img đọc được (không gửi được Bearer); ETag để lần sau chỉ tốn một yêu cầu 304. */
    @Operation(summary = "Đọc ảnh đại diện của một tài khoản")
    @GetMapping("/avatars/{userId}")
    public ResponseEntity<byte[]> read(@PathVariable long userId,
                                       @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        return avatars.read(userId).map(image -> {
            if (image.etag().equals(ifNoneMatch)) {
                return ResponseEntity.status(304).eTag(image.etag()).<byte[]>build();
            }
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
                    .cacheControl(CacheControl.noCache()).eTag(image.etag())
                    .header("X-Content-Type-Options", "nosniff").body(image.bytes());
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }
}
