package com.vsos.backend.security;

/**
 * Phiên đăng nhập của một tài khoản vừa bị thu hồi (đăng nhập nơi khác, đăng xuất, đổi hoặc đặt lại mật khẩu, đổi xác thực hai bước).
 * Token cũ đã bị từ chối ở mọi yêu cầu REST; người nghe sự kiện này đóng các kênh sống lâu (vd. chat SSE) vốn chỉ kiểm token lúc nối.
 * Phát qua {@code ApplicationEventPublisher}; người nghe dùng {@code @TransactionalEventListener(AFTER_COMMIT, fallbackExecution = true)}
 * để chỉ hành động sau khi việc thu hồi đã commit.
 */
public record SessionRevokedEvent(long userId) {
}
