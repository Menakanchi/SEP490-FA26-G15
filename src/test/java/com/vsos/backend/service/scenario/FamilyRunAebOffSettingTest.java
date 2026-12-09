package com.vsos.backend.service.scenario;

import com.vsos.backend.common.Json;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Thiết lập "chạy kèm lượt AEB tắt" lưu trên họ ({@code scenarios.run_aeb_off}, migration 040). */
class FamilyRunAebOffSettingTest {
    private Db db;
    private FamilyService families;

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        families = new FamilyService(db);
    }

    private void scenario(Object runAebOff) {
        Map<String, Object> data = new HashMap<>(Json.obj("id", 20L, "project_id", 1L));
        data.put("run_aeb_off", runAebOff);
        when(db.first(startsWith("SELECT * FROM scenarios"), any(Object[].class))).thenReturn(new Row(data));
    }

    @Test
    void readsTheStoredSettingAndDefaultsToOn() {
        scenario(false);
        assertThat(families.runAebOff(1L, 20L)).isFalse();
        scenario(0);
        assertThat(families.runAebOff(1L, 20L)).isFalse();
        scenario(true);
        assertThat(families.runAebOff(1L, 20L)).isTrue();
        // DB chưa chạy migration 040 (không có cột) hoặc họ không tồn tại: bật, đúng mặc định baseline đo cả AEB tắt (ADR-055).
        scenario(null);
        assertThat(families.runAebOff(1L, 20L)).isTrue();
        when(db.first(startsWith("SELECT * FROM scenarios"), any(Object[].class))).thenReturn(null);
        assertThat(families.runAebOff(1L, 20L)).isTrue();
    }

    @Test
    void savesOnlyWithinTheProjectAndRejectsUnknownFamily() {
        when(db.update(startsWith("UPDATE scenarios SET run_aeb_off"), any(Object[].class))).thenReturn(1);
        assertThat(families.setRunAebOff(1L, 20L, false)).containsEntry("scenario_id", 20L).containsEntry("run_aeb_off", false);
        verify(db).update(startsWith("UPDATE scenarios SET run_aeb_off = ? WHERE id = ? AND project_id = ?"), eq(false), eq(20L), eq(1L));

        when(db.update(startsWith("UPDATE scenarios SET run_aeb_off"), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> families.setRunAebOff(2L, 20L, true)).isInstanceOf(RuntimeException.class);
    }
}
