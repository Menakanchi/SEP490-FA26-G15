package com.vsos.backend.service.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vsos.backend.dto.auth.AuthRequests.*;
import com.vsos.backend.dto.auth.LoginRequest;
import com.vsos.backend.dto.auth.RegisterRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRequestRedactionTest {
    @Test void authenticationRequestsNeverExposePasswordsOrCodesThroughToString() {
        String password = "Secret-password-2026";
        String code = "249866";
        var requests = List.of(
                new ActivationRequest(code, password),
                new PasswordResetRequest("user@example.com", code, password),
                new PasswordChangeRequest(password, password),
                new RegisterVerifyRequest("user@example.com", code, "Example User", password),
                new MfaPasswordRequest(password),
                new MfaConfirmRequest(password, code),
                LoginRequest.builder().email("user@example.com").password(password).mfaCode(code).build(),
                RegisterRequest.builder().email("user@example.com").password(password).build());
        for (Object request : requests) assertThat(request.toString()).doesNotContain(password, code);
    }

    @Test void redactionDoesNotChangeActivationJsonContract() throws Exception {
        var mapper = new ObjectMapper();
        var request = mapper.readValue("{\"code\":\"249866\",\"new_password\":\"Secret-password-2026\"}", ActivationRequest.class);
        assertThat(request.code()).isEqualTo("249866");
        assertThat(request.newPassword()).isEqualTo("Secret-password-2026");
        assertThat(mapper.readTree(mapper.writeValueAsString(request)).get("new_password").asText()).isEqualTo("Secret-password-2026");
    }
}
