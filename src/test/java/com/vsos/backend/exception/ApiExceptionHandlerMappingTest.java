package com.vsos.backend.exception;

import org.junit.jupiter.api.Test;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;

import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Hai {@code @ExceptionHandler} cùng một loại lỗi (kể cả handler sẵn có của {@code ResponseEntityExceptionHandler}, ví dụ
 * {@code MaxUploadSizeExceededException}) làm Spring không khởi động được; test slice không nạp đủ context nên không bắt được.
 */
class ApiExceptionHandlerMappingTest {

    @Test
    void exceptionHandlersAreNotAmbiguous() {
        assertThatCode(() -> new ExceptionHandlerMethodResolver(ApiExceptionHandler.class)).doesNotThrowAnyException();
    }
}
