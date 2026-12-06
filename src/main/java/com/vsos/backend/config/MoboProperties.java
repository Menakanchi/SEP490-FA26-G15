package com.vsos.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình bộ đề xuất MOBO bằng thư viện Python BoTorch (prefix {@code vehicsim.mobo}).
 *
 * @param python         đường dẫn Python có cài BoTorch; để trống sẽ tự tìm {@code mobo/.venv}
 * @param script         đường dẫn script cầu nối JSON, mặc định {@code mobo/bridge.py}
 * @param timeoutSeconds thời gian chờ tối đa cho mỗi lần gọi đề xuất
 */
@ConfigurationProperties(prefix = "vehicsim.mobo")
public record MoboProperties(
        String python,
        String script,
        int timeoutSeconds) {
}
