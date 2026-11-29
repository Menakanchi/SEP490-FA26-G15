package com.vsos.backend.dto.vehicle;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/** ADR-077: ADMIN thêm mẫu xe (đủ thông số) và chỉ đổi tên hiển thị; thông số vật lý không sửa sau khi tạo. */
public final class AdminVehicleRequests {
    private AdminVehicleRequests() {}

    private static final String REQUIRED = "Thông tin bắt buộc không được để trống";
    private static final String POSITIVE = "Giá trị phải lớn hơn 0";
    private static final String RANGE = "Giá trị nằm ngoài phạm vi cho phép";

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreateVehicle(
            @NotBlank(message = REQUIRED) @Size(max = 100, message = "Blueprint tối đa 100 ký tự")
            @Pattern(regexp = "^vehicle\\.[a-z0-9_]+\\.[a-z0-9_]+$", message = "Blueprint CARLA có dạng vehicle.<hãng>.<mẫu>, chữ thường")
            String carlaBlueprintId,
            @Size(max = 150, message = "Tên hiển thị tối đa 150 ký tự") String displayName,
            @NotNull(message = REQUIRED) @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "30", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal lengthM,
            @NotNull(message = REQUIRED) @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "10", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal widthM,
            @NotNull(message = REQUIRED) @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "10", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal heightM,
            @NotNull(message = REQUIRED) Integer numWheels,
            @NotNull(message = REQUIRED) @DecimalMin(value = "1", message = POSITIVE) @DecimalMax(value = "100000", message = RANGE) @Digits(integer = 6, fraction = 2, message = RANGE) BigDecimal massKg,
            @NotNull(message = REQUIRED) @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "30", message = RANGE) @Digits(integer = 3, fraction = 2, message = RANGE) BigDecimal maxBrakeDecelMps2,
            @DecimalMin(value = "0.001", message = POSITIVE) @DecimalMax(value = "9.999", message = RANGE) @Digits(integer = 1, fraction = 3, message = RANGE) BigDecimal dragCoefficient,
            @DecimalMin(value = "0.01", message = POSITIVE) @DecimalMax(value = "99.99", message = RANGE) @Digits(integer = 2, fraction = 2, message = RANGE) BigDecimal tireFriction,
            @DecimalMin(value = "1", message = POSITIVE) @DecimalMax(value = "999999", message = RANGE) @Digits(integer = 6, fraction = 2, message = RANGE) BigDecimal maxBrakeTorqueNm,
            @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "20", message = RANGE) @Digits(integer = 2, fraction = 3, message = RANGE) BigDecimal wheelbaseM,
            @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "200", message = RANGE) @Digits(integer = 4, fraction = 2, message = RANGE) BigDecimal maxSpeedMps,
            @DecimalMin(value = "0.1", message = POSITIVE) @DecimalMax(value = "30", message = RANGE) @Digits(integer = 3, fraction = 2, message = RANGE) BigDecimal carlaFullBrakeDecelMps2,
            @DecimalMin(value = "-99", message = RANGE) @DecimalMax(value = "99", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal centerOfMassX,
            @DecimalMin(value = "-99", message = RANGE) @DecimalMax(value = "99", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal centerOfMassY,
            @DecimalMin(value = "-99", message = RANGE) @DecimalMax(value = "99", message = RANGE) @Digits(integer = 3, fraction = 3, message = RANGE) BigDecimal centerOfMassZ) {}

    /** Chỉ tên hiển thị; mọi thông số vật lý giữ nguyên để run cũ tái lập được (bất biến 4). */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record UpdateVehicle(@Size(max = 150, message = "Tên hiển thị tối đa 150 ký tự") String displayName) {}
}
