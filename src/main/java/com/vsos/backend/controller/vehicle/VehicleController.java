package com.vsos.backend.controller.vehicle;

import com.vsos.backend.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;
import java.util.Map;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.vehicle.VehicleCatalogService;

/** Màn "Phương tiện": danh mục mẫu xe CARLA. Chỉ đọc, mọi role đã đăng nhập xem model đang hiện (thông số xe cố định, ADR-038; ADMIN thêm / ẩn ở AdminVehicleController, ADR-077). */
@RestController
@RequestMapping("/api/v1/vehicsim/vehicles")
@RequiredArgsConstructor
@Tag(name = "VehicSim", description = "Vòng AEB 6 bước: mô tả → biến thể → baseline → lỗi → candidate → regression → Reviewer quyết định")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class VehicleController {

    private final VehicleCatalogService catalog;
    private final VehicSimAccess access;

    @Operation(summary = "Danh sách mẫu xe CARLA, xe project đang dùng đứng đầu",
            description = "Không cần project: chưa có project thì vẫn trả đủ danh mục, in_use = false và run_count = 0.")
    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserDetails user) {
        return catalog.list(projectIdForCatalog(user));
    }

    @Operation(summary = "Chi tiết mẫu xe: thông số vật lý, cảm biến, số run theo bộ mô phỏng",
            description = "Không cần project: chưa có project thì in_use = false, run_count = 0, usage rỗng.")
    @GetMapping("/{vehicleId}")
    public Map<String, Object> detail(@AuthenticationPrincipal UserDetails user, @PathVariable long vehicleId) {
        return catalog.detail(projectIdForCatalog(user), vehicleId);
    }

    /** Manager xem catalog chung, không tự động lấy thống kê của project nhóm bất kỳ. */
    private Long projectIdForCatalog(UserDetails user) {
        return "MANAGER".equals(VehicSimAccess.roleOf(user)) ? null : access.projectIdOrNull();
    }
}
