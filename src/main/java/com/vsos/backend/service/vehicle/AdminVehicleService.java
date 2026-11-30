package com.vsos.backend.service.vehicle;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.common.audit.AuditLog;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.CreateVehicle;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.UpdateVehicle;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ADR-077: ADMIN quản lý danh mục mẫu xe — thêm, đổi tên hiển thị, ẩn / hiện; không xoá và không sửa thông số vật lý
 * (run cũ phải tái lập được với đúng thông số). Ẩn = {@code is_hidden = TRUE} (ADR-080): mẫu xe biến khỏi danh mục và lựa chọn xe
 * của mọi role khác; project / run đang dùng xe đó giữ nguyên. {@code is_supported} là chuyện khác: FALSE = chỉ để xem.
 */
@Service
public class AdminVehicleService {

    private static final Set<Integer> WHEELS = Set.of(2, 4, 6);

    private final Db db;
    private final VehicleCatalogService catalog;

    public AdminVehicleService(Db db, VehicleCatalogService catalog) {
        this.db = db;
        this.catalog = catalog;
    }

    /** Mọi mẫu xe, kể cả đang ẩn, kèm số project và số run trên toàn hệ thống. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Row row : db.list("""
                SELECT m.*,
                       (SELECT COUNT(*) FROM projects p WHERE p.carla_vehicle_model_id = m.id) AS project_count,
                       (SELECT COUNT(*) FROM simulation_runs r WHERE r.carla_vehicle_model_id = m.id) AS total_run_count
                  FROM carla_vehicle_models m ORDER BY m.is_hidden, m.id DESC
                """)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.lng("id"));
            item.put("carla_blueprint_id", row.str("carla_blueprint_id"));
            item.put("display_name", row.str("display_name"));
            item.put("length_m", row.dbl("length_m"));
            item.put("width_m", row.dbl("width_m"));
            item.put("height_m", row.dbl("height_m"));
            item.put("mass_kg", row.dbl("mass_kg"));
            item.put("max_brake_decel_mps2", row.dbl("max_brake_decel_mps2"));
            item.put("is_supported", row.bool("is_supported"));
            item.put("is_hidden", row.bool("is_hidden"));
            item.put("project_count", row.lng("project_count"));
            item.put("total_run_count", row.lng("total_run_count"));
            out.add(item);
        }
        return out;
    }

    /** Chi tiết như màn Phương tiện (thông số, cảm biến) cộng tên hiển thị gốc và số dùng trên toàn hệ thống. */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        Row row = require(id, false);
        Map<String, Object> out = catalog.detail(null, id);
        out.put("display_name", row.str("display_name"));
        out.put("is_hidden", row.bool("is_hidden"));
        out.put("num_wheels", row.getInt("num_wheels"));
        out.put("project_count", count("SELECT COUNT(*) FROM projects WHERE carla_vehicle_model_id = ?", id));
        out.put("total_run_count", count("SELECT COUNT(*) FROM simulation_runs WHERE carla_vehicle_model_id = ?", id));
        return out;
    }

    @Transactional
    public Map<String, Object> create(long actor, CreateVehicle b) {
        if (!WHEELS.contains(b.numWheels())) throw new InvalidRequestException("Số bánh chỉ nhận 2, 4 hoặc 6");
        boolean anyCom = b.centerOfMassX() != null || b.centerOfMassY() != null || b.centerOfMassZ() != null;
        boolean allCom = b.centerOfMassX() != null && b.centerOfMassY() != null && b.centerOfMassZ() != null;
        if (anyCom && !allCom) throw new InvalidRequestException("Trọng tâm cần đủ x, y, z hoặc để trống cả ba");
        String blueprint = b.carlaBlueprintId().strip();
        if (db.first("SELECT id FROM carla_vehicle_models WHERE carla_blueprint_id = ?", blueprint) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Blueprint này đã có trong danh mục");
        }
        long id = db.insert("""
                INSERT INTO carla_vehicle_models (carla_blueprint_id, display_name, length_m, width_m, height_m, num_wheels, mass_kg,
                    drag_coefficient, center_of_mass_x_m, center_of_mass_y_m, center_of_mass_z_m, tire_friction, max_brake_torque_nm,
                    wheelbase_m, max_speed_mps, max_brake_decel_mps2, carla_full_brake_decel_mps2, is_supported)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TRUE)
                """, blueprint, blankToNull(b.displayName()), b.lengthM(), b.widthM(), b.heightM(), b.numWheels(), b.massKg(),
                b.dragCoefficient(), b.centerOfMassX(), b.centerOfMassY(), b.centerOfMassZ(), b.tireFriction(), b.maxBrakeTorqueNm(),
                b.wheelbaseM(), b.maxSpeedMps(), b.maxBrakeDecelMps2(), b.carlaFullBrakeDecelMps2());
        AuditLog.event("vehicle.create", "success", "vehicle_id", id, "by", actor);
        return detail(id);
    }

    /** Chỉ đổi tên hiển thị (ADR-077); thông số vật lý không có đường sửa. */
    @Transactional
    public Map<String, Object> rename(long actor, long id, UpdateVehicle b) {
        require(id, true);
        db.update("UPDATE carla_vehicle_models SET display_name = ? WHERE id = ?", blankToNull(b.displayName()), id);
        AuditLog.event("vehicle.rename", "success", "vehicle_id", id, "by", actor);
        return detail(id);
    }

    /** Ẩn / hiện mẫu xe. Không cho ẩn mẫu xe cuối cùng đang hiện: tạo project mới cần ít nhất một xe. */
    @Transactional
    public Map<String, Object> setHidden(long actor, long id, boolean hidden) {
        Row row = require(id, true);
        // Còn ít nhất một model cho project chọn được (đang hỗ trợ và không ẩn).
        if (hidden && !row.bool("is_hidden") && row.bool("is_supported")
                && count("SELECT COUNT(*) FROM carla_vehicle_models WHERE is_supported = TRUE AND is_hidden = FALSE") <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần giữ ít nhất một mẫu xe đang hiện để tạo project");
        }
        db.update("UPDATE carla_vehicle_models SET is_hidden = ? WHERE id = ?", hidden, id);
        AuditLog.event(hidden ? "vehicle.hide" : "vehicle.show", "success", "vehicle_id", id, "by", actor);
        return detail(id);
    }

    private long count(String sql, Object... args) {
        return ((Number) db.scalar(sql, args)).longValue();
    }

    private Row require(long id, boolean lock) {
        Row row = db.first("SELECT * FROM carla_vehicle_models WHERE id = ?" + (lock ? " FOR UPDATE" : ""), id);
        if (row == null) throw new NotFoundException("mẫu xe");
        return row;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
