package com.vsos.backend.security;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.service.auth.OtpService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Tin chat có hạn mức riêng: không bị hạn mức tạo họ/candidate (mặc định 30 / 15 phút) chặn giữa cuộc trò chuyện bình thường. */
class ChatMessageLimitTest {

    // writesPerWindow = 1: nếu chat còn dùng chung hạn mức này thì phép kiểm bên dưới sẽ thấy giá trị 1 thay vì 120.
    private static final VehicSimProperties PROPS = new VehicSimProperties("kinematic", "", "", "", "inline", 60, 1, "python", "worker", false, 1, 1000);

    private final OtpService otp = mock(OtpService.class);
    private final VehicSimAccess access = new VehicSimAccess(otp, PROPS, mock(ProjectAccess.class));

    @Test
    void chatMessagesUseTheirOwnBucketAndALimitWellAboveTheCreateQuota() {
        access.limitChatMessages(7L);

        verify(otp).hitRateLimit("vs_workspace_chat", "7", VehicSimAccess.CHAT_MESSAGES_PER_WINDOW);
        assertThat(VehicSimAccess.CHAT_MESSAGES_PER_WINDOW).isGreaterThan(30);
    }

    @Test
    void exceedingTheChatQuotaIsATooManyRequestsWithAChatSpecificMessage() {
        when(otp.hitRateLimit("vs_workspace_chat", "7", VehicSimAccess.CHAT_MESSAGES_PER_WINDOW)).thenReturn(true);

        assertThatThrownBy(() -> access.limitChatMessages(7L)).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
            assertThat(e.getReason()).contains("gửi tin");
        });
    }

    @Test
    void theCreateQuotaStaysIndependentOfChat() {
        access.limitWrites(7L, "run");

        verify(otp).hitRateLimit("vs_run", "7", 1);
        verify(otp, never()).hitRateLimit("vs_workspace_chat", "7", 1);
    }
}