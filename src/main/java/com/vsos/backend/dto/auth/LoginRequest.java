package com.vsos.backend.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoginRequest {

    /** Email hoặc tên tài khoản (migration 031); giữ tên trường {@code email} để client cũ không đổi. */
    @NotBlank(message = "Email hoặc tên tài khoản không được để trống")
    @Size(max = 255, message = "Email hoặc tên tài khoản tối đa 255 ký tự")
    private String email;

    @NotBlank(message = "Mật khẩu không được để trống")
    @Size(max = 128, message = "Mật khẩu tối đa 128 ký tự")
    private String password;

    @com.fasterxml.jackson.annotation.JsonProperty("mfa_code")
    @Size(max = 64, message = "Mã xác thực quá dài")
    private String mfaCode;
}
