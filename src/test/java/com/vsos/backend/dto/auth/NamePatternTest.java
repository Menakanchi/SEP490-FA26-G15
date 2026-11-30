package com.vsos.backend.dto.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.vsos.backend.entity.enums.RoleCode;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Họ tên chỉ nhận chữ cái (kể cả tiếng Việt có dấu), khoảng trắng, ' - . ; không nhận số hay ký tự đặc biệt. */
class NamePatternTest {
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private static boolean nameRejected(String name) {
        var profile = VALIDATOR.validate(new AuthRequests.ProfileUpdateRequest(name));
        var admin = VALIDATOR.validate(new AdminRequests.UserRequest("a@example.invalid", name, null, name, RoleCode.ENGINEER, true, null));
        var register = VALIDATOR.validate(RegisterRequest.builder().email("a@example.invalid").password("Password-2026")
                .lastName(name).middleName(name).firstName(name).build());
        boolean profileRejected = profile.stream().anyMatch(v -> v.getMessage().equals(AuthRequests.NAME_RULE));
        assertThat(admin.stream().anyMatch(v -> v.getMessage().equals(AuthRequests.NAME_RULE))).isEqualTo(profileRejected);
        assertThat(register.stream().anyMatch(v -> v.getMessage().equals(AuthRequests.NAME_RULE))).isEqualTo(profileRejected);
        return profileRejected;
    }

    @ParameterizedTest
    @ValueSource(strings = {"Nguyễn Văn An", "Đàm Quang Trung", "O'Brien", "Lê-Phạm", "Mary J. Blige", "Ngô Thị Thu Hà"})
    void lettersWithVietnameseMarksAreAccepted(String name) {
        assertThat(nameRejected(name)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"An2", "Nguyễn Văn 3", "123", "Trung_Dam", "An@vsos", "Lê <b>"})
    void digitsAndOtherSymbolsAreRejected(String name) {
        assertThat(nameRejected(name)).isTrue();
    }

    @org.junit.jupiter.api.Test
    void anEmptyOptionalMiddleNameStaysAllowed() {
        var request = RegisterRequest.builder().email("a@example.invalid").password("Password-2026")
                .lastName("Nguyễn").middleName("").firstName("An").build();
        assertThat(VALIDATOR.validate(request)).isEmpty();
    }
}
