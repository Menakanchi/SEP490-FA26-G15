package com.vsos.backend.service.simulation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.scenario.FamilyService;
import com.vsos.backend.common.Json;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.web.server.ResponseStatusException;

/** Chạy một số biến thể của họ: danh sách rỗng hoặc có id không thuộc họ phải bị từ chối trước khi tạo run. */
class RunFamilySubsetTest {
    private Db db;
    private RunService runs;

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        FamilyService families = mock(FamilyService.class);
        Queries queries = mock(Queries.class);
        when(db.first(anyString(), any(Object[].class))).thenReturn(new Row(Json.obj("id", 3L, "status", "BASELINE")));
        when(queries.baselineVersion(anyLong())).thenReturn(new Row(Json.obj("id", 9L, "status", "BASELINE")));
        when(families.latestBaseVersionId(3L)).thenReturn(100L);
        when(families.variantsOf(100L)).thenReturn(List.of(new Row(Json.obj("id", 11L)), new Row(Json.obj("id", 12L))));
        runs = new RunService(db, queries, mock(VehicSimProperties.class), mock(TaskExecutor.class), mock(ApplicationEventPublisher.class),
                null, families, mock(com.vsos.backend.service.analysis.FailureAnalysisService.class));
    }

    @Test
    void emptySelectionIsRejected() {
        assertThatThrownBy(() -> runs.runFamily(1, 3, 7, null, false, List.of())).isInstanceOf(ResponseStatusException.class);
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    void variantOutsideTheFamilyIsRejected() {
        assertThatThrownBy(() -> runs.runFamily(1, 3, 7, null, false, List.of(11L, 99L))).isInstanceOf(ResponseStatusException.class);
        verify(db, never()).insert(anyString(), any(Object[].class));
    }
}
