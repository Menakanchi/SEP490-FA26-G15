package com.vsos.backend.exception.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Returned only after the account password has been verified. */
public class MfaRequiredException extends ResponseStatusException {
    public MfaRequiredException() {
        super(HttpStatus.UNAUTHORIZED, "Cần mã xác thực hoặc mã khôi phục hợp lệ.");
    }
}
