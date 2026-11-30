package com.vsos.backend.service.vehicle;

import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.CreateVehicle;
import com.vsos.backend.dto.vehicle.AdminVehicleRequests.UpdateVehicle;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** ADR-077: thêm / đổi tên / ẩn mẫu xe; không có đường sửa thông số; không ẩn mẫu xe cuối cùng. */
class AdminVehicleServiceTest {

    private Db db;
    private VehicleCatalogService catalog;
    private AdminVehicleService service;

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        catalog = mock(VehicleCatalogService.class);
        service = new AdminVehicleService(db, catalog);
        when(catalog.detail(isNull(), anyLong())).thenReturn(new HashMap<>());
        when(db.scalar(startsWith("SELECT COUNT(*) FROM projects"), any(Object[].class))).thenReturn(0L);
        when(db.scalar(startsWith("SELECT COUNT(*) FROM simulation_runs"), any(Object[].class))).thenReturn(0L);
    }

    private static Row model(boolean supported) {
        return model(supported, false);
    }

    private static Row model(boolean supported, boolean hidden) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", 3L);
        m.put("display_name", "Xe");
        m.put("num_wheels", 4);
        m.put("is_supported", supported ? 1 : 0);
        m.put("is_hidden", hidden ? 1 : 0);
        return new Row(m);
    }

    private static CreateVehicle create(String blueprint, int wheels, BigDecimal comX, BigDecimal comY, BigDecimal comZ) {
        BigDecimal one = BigDecimal.ONE;
        return new CreateVehicle(blueprint, "Xe mới", new BigDecimal("4.5"), new BigDecimal("1.9"), new BigDecimal("1.5"), wheels,
                new BigDecimal("1800"), new BigDecimal("9.5"), null, null, null, null, null, one, comX, comY, comZ);
    }

    @Test
    void createInsertsVisibleModelWithAllSpecs() {
        when(db.insert(startsWith("INSERT INTO carla_vehicle_models"), any(Object[].class))).thenReturn(3L);
        when(db.first(startsWith("SELECT * FROM carla_vehicle_models WHERE id = ?"), any(Object[].class))).thenReturn(model(true));
        service.create(1L, create("vehicle.tesla.model3", 4, null, null, null));
        verify(db).insert(contains("is_supported"), any(Object[].class));
    }

    @Test
    void createRejectsDuplicateBlueprintBadWheelsAndPartialCenterOfMass() {
        assertThatThrownBy(() -> service.create(1L, create("vehicle.a.b", 3, null, null, null))).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.create(1L, create("vehicle.a.b", 4, BigDecimal.ONE, null, null))).isInstanceOf(InvalidRequestException.class);
        when(db.first(eq("SELECT id FROM carla_vehicle_models WHERE carla_blueprint_id = ?"), any(Object[].class))).thenReturn(model(true));
        assertThatThrownBy(() -> service.create(1L, create("vehicle.a.b", 4, null, null, null))).isInstanceOf(ResponseStatusException.class);
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    void renameOnlyTouchesDisplayName() {
        when(db.first(startsWith("SELECT * FROM carla_vehicle_models WHERE id = ?"), any(Object[].class))).thenReturn(model(true));
        service.rename(1L, 3L, new UpdateVehicle("Tên mới"));
        verify(db).update(eq("UPDATE carla_vehicle_models SET display_name = ? WHERE id = ?"), eq("Tên mới"), eq(3L));
        verify(db, times(1)).update(anyString(), any(Object[].class));
    }

    private static final String SELECTABLE = "SELECT COUNT(*) FROM carla_vehicle_models WHERE is_supported = TRUE AND is_hidden = FALSE";

    @Test
    void hidingUsesIsHiddenAndKeepsAtLeastOneSelectableModel() {
        // ADR-080: ẩn ghi is_hidden, không đụng is_supported.
        when(db.first(startsWith("SELECT * FROM carla_vehicle_models WHERE id = ?"), any(Object[].class))).thenReturn(model(true));
        when(db.scalar(eq(SELECTABLE), any(Object[].class))).thenReturn(1L);
        assertThatThrownBy(() -> service.setHidden(1L, 3L, true)).isInstanceOf(ResponseStatusException.class);

        when(db.scalar(eq(SELECTABLE), any(Object[].class))).thenReturn(2L);
        service.setHidden(1L, 3L, true);
        verify(db).update(eq("UPDATE carla_vehicle_models SET is_hidden = ? WHERE id = ?"), eq(true), eq(3L));
        service.setHidden(1L, 3L, false);
        verify(db).update(eq("UPDATE carla_vehicle_models SET is_hidden = ? WHERE id = ?"), eq(false), eq(3L));
        verify(db, never()).update(contains("is_supported"), any(Object[].class));
    }

    @Test
    void viewOnlyModelCanBeHiddenWithoutTheSelectableGuard() {
        // Xe chỉ để xem (is_supported = FALSE, vd. xe tải HGV) không phải xe cho chọn cuối cùng.
        when(db.first(startsWith("SELECT * FROM carla_vehicle_models WHERE id = ?"), any(Object[].class))).thenReturn(model(false));
        when(db.scalar(eq(SELECTABLE), any(Object[].class))).thenReturn(1L);
        service.setHidden(1L, 3L, true);
        verify(db).update(eq("UPDATE carla_vehicle_models SET is_hidden = ? WHERE id = ?"), eq(true), eq(3L));
    }
}
