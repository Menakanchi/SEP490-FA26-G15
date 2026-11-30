package com.vsos.backend.controller.vehicle;

import com.vsos.backend.config.OpenApiConfig;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.CreateVehicle;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.UpdateVehicle;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.vehicle.AdminVehicleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** ADR-077: ADMIN quản trị danh mục mẫu xe — thêm, đổi tên, ẩn / hiện; không xoá, không sửa thông số. */
@RestController
@RequestMapping("/api/v1/vehicsim/admin/vehicles")
@Tag(name = "Admin", description = "Quản trị hệ thống")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminVehicleController {

    private final AdminVehicleService service;
    private final VehicSimAccess access;

    public AdminVehicleController(AdminVehicleService service, VehicSimAccess access) {
        this.service = service;
        this.access = access;
    }

    @Operation(summary = "Mọi mẫu xe, kể cả đang ẩn")
    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserDetails user) {
        VehicSimAccess.requireAdmin(user);
        return service.list();
    }

    @Operation(summary = "Chi tiết mẫu xe")
    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable long id, @AuthenticationPrincipal UserDetails user) {
        VehicSimAccess.requireAdmin(user);
        return service.detail(id);
    }

    @Operation(summary = "Thêm mẫu xe (đủ thông số; không sửa được sau khi tạo)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody CreateVehicle body, @AuthenticationPrincipal UserDetails user) {
        return service.create(writer(user), body);
    }

    @Operation(summary = "Đổi tên hiển thị của mẫu xe")
    @PutMapping("/{id}")
    public Map<String, Object> rename(@PathVariable long id, @Valid @RequestBody UpdateVehicle body, @AuthenticationPrincipal UserDetails user) {
        return service.rename(writer(user), id, body);
    }

    @Operation(summary = "Ẩn mẫu xe khỏi danh mục của mọi role khác")
    @PostMapping("/{id}/hide")
    public Map<String, Object> hide(@PathVariable long id, @AuthenticationPrincipal UserDetails user) {
        return service.setHidden(writer(user), id, true);
    }

    @Operation(summary = "Hiện lại mẫu xe")
    @PostMapping("/{id}/show")
    public Map<String, Object> show(@PathVariable long id, @AuthenticationPrincipal UserDetails user) {
        return service.setHidden(writer(user), id, false);
    }

    private long writer(UserDetails user) {
        long id = VehicSimAccess.requireAdmin(user);
        access.limitWrites(id, "admin");
        return id;
    }
}
