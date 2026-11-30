package com.vsos.backend.service.simulation;

import com.vsos.backend.common.Json;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.scenario.FamilyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * "Chạy thêm lượt AEB tắt": run OFF phải có cùng số lần lặp với run ON của cùng biến thể, vì phân tích chỉ ghép cặp đối chứng ON/OFF
 * có cùng {@code repetition}. Tình huống thật: một run ON trước đó bị hủy (vẫn giữ số 1), chạy lại kèm AEB tắt thì ON lên 2 còn OFF là 1
 * và cặp không bao giờ ghép được.
 */
class RunFamilyAebOffPairingTest {
    private static final long PROJECT = 1L, SCENARIO = 20L, USER = 5L, AEB = 7L, VEHICLE = 3L;
    private Db db;
    private final List<Object[]> inserts = new ArrayList<>();
    private RunService service;
    private FamilyService families;

    private static Row row(Object... keyValues) {
        return new Row(Json.obj(keyValues));
    }

    /** Giá trị của một cột trong lời gọi {@code db.insert(sql, args...)}, dò theo danh sách cột của chính câu INSERT. */
    private static Object arg(Object[] insert, String column) {
        String sql = (String) insert[0];
        List<String> names = Arrays.stream(sql.substring(sql.indexOf('(') + 1, sql.indexOf(')')).split(",")).map(String::strip).toList();
        return insert[names.indexOf(column) + 1];
    }

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        Queries queries = mock(Queries.class);
        families = mock(FamilyService.class);
        // Chế độ chạy không phải "inline": dispatch giao cho executor giả, test không chạy mô phỏng.
        VehicSimProperties props = new VehicSimProperties("kinematic", "", "0.9.16", "", "thread", 60, 1, "python", "worker", false, 1000, 1000);
        when(db.first(startsWith("SELECT * FROM scenarios"), any(Object[].class))).thenReturn(row("id", SCENARIO));
        when(queries.baselineVersion(PROJECT)).thenReturn(row("id", AEB, "status", "BASELINE"));
        when(queries.activeVehicle(PROJECT)).thenReturn(row("id", VEHICLE));
        when(families.variantsOf(anyLong())).thenReturn(List.of(
                row("id", 101L, "scenario_ir_json", Json.write(Json.obj("category", "CP_CROSSING"))),
                row("id", 102L, "scenario_ir_json", Json.write(Json.obj("category", "CP_CROSSING")))));
        when(db.scalar(startsWith("SELECT COUNT(*) FROM simulation_runs WHERE created_by_user_id"), any(Object[].class))).thenReturn(0L);
        // Mỗi biến thể đã có một run ON số 1 (bị hủy) và chưa có run OFF nào.
        when(db.scalar(startsWith("SELECT COALESCE(MAX(repetition), 0)"), any(Object[].class)))
                .thenAnswer(inv -> "ON".equals(inv.getArgument(3)) ? 1L : 0L);
        when(db.insert(startsWith("INSERT INTO simulation_runs"), any(Object[].class))).thenAnswer(inv -> {
            inserts.add(inv.getArguments());
            return 100L + inserts.size();
        });
        service = new RunService(db, queries, props, mock(TaskExecutor.class), mock(ApplicationEventPublisher.class),
                mock(TransactionTemplate.class), families, mock(com.vsos.backend.service.analysis.FailureAnalysisService.class));
    }

    @Test
    void offRunsShareTheRepetitionOfTheirOnRunEvenAfterACancelledOnRun() {
        List<Long> ids = service.runFamily(PROJECT, SCENARIO, USER, null, true);

        assertThat(inserts).hasSize(4);
        assertThat(inserts).extracting(i -> arg(i, "aeb_mode")).containsExactly("ON", "OFF", "ON", "OFF");
        assertThat(inserts).extracting(i -> arg(i, "scenario_version_id")).containsExactly(101L, 101L, 102L, 102L);
        // ON lẽ ra là 2, OFF lẽ ra là 1: cả hai dùng chung số lớn hơn nên phân tích ghép được cặp.
        assertThat(inserts).extracting(i -> ((Number) arg(i, "repetition")).longValue()).containsOnly(2L);
        assertThat(inserts).extracting(i -> arg(i, "random_seed")).containsExactly(
                RunService.seedFor(101L), RunService.seedFor(101L), RunService.seedFor(102L), RunService.seedFor(102L));
        // Thứ tự dispatch giữ như cũ: mọi run ON trước, rồi mới tới run OFF.
        assertThat(ids).containsExactly(101L, 103L, 102L, 104L);
    }

    @Test
    void withoutAebOffOnlyOnRunsAreCreated() {
        List<Long> ids = service.runFamily(PROJECT, SCENARIO, USER, null, false);

        assertThat(inserts).extracting(i -> arg(i, "aeb_mode")).containsExactly("ON", "ON");
        assertThat(inserts).extracting(i -> ((Number) arg(i, "repetition")).longValue()).containsOnly(2L);
        assertThat(ids).hasSize(2);
    }

    /** Tạo / sửa họ có "Chạy cơ sở" (runFamily 4 tham số): trước đây luôn bỏ lượt AEB tắt; nay theo thiết lập lưu trên họ. */
    @Test
    void runFromFamilyFormFollowsTheFamilyAebOffSetting() {
        when(families.runAebOff(PROJECT, SCENARIO)).thenReturn(true);
        service.runFamily(PROJECT, SCENARIO, USER, null);
        assertThat(inserts).extracting(i -> arg(i, "aeb_mode")).containsExactly("ON", "OFF", "ON", "OFF");

        inserts.clear();
        when(families.runAebOff(PROJECT, SCENARIO)).thenReturn(false);
        service.runFamily(PROJECT, SCENARIO, USER, null);
        assertThat(inserts).extracting(i -> arg(i, "aeb_mode")).containsExactly("ON", "ON");
    }

    @Test
    void repetitionIsTheHighestExistingNumberPlusOneSoGapsNeverReuseANumber() {
        when(db.scalar(startsWith("SELECT COALESCE(MAX(repetition), 0)"), any(Object[].class))).thenReturn(3L);
        service.runFamily(PROJECT, SCENARIO, USER, null, true);
        assertThat(inserts).extracting(i -> ((Number) arg(i, "repetition")).longValue()).containsOnly(4L);
    }
}
