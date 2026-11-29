package com.vsos.backend.controller.simulation;

import com.vsos.backend.common.analysis.FailureAnalysisJson;
import com.vsos.backend.entity.enums.RoleCode;
import com.vsos.backend.entity.user.Role;
import com.vsos.backend.entity.user.User;
import com.vsos.backend.security.CustomUserDetails;
import com.vsos.backend.security.VehicSimAccess;
import com.vsos.backend.service.simulation.RunCollectionService;
import com.vsos.backend.service.simulation.RunService;
import com.vsos.backend.service.simulation.SimulationViewService;
import com.vsos.backend.service.simulation.TelemetryMetricsService;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CarlaResultBodyLimitTest {
    @Test void streamingStopsAtLimitAndLeavesValidBytesUnchanged() throws Exception {
        var runs = mock(RunService.class);
        var access = mock(VehicSimAccess.class);
        when(access.projectId()).thenReturn(9L);
        var controller = new SimulationController(mock(SimulationViewService.class), runs, mock(TelemetryMetricsService.class), access, mock(RunCollectionService.class));
        var user = new CustomUserDetails(User.builder().id(7L).email("demo@example.invalid").passwordHash("unused")
                .role(Role.builder().code(RoleCode.ENGINEER).name("Engineer").build()).build());
        int limit = FailureAnalysisJson.SOURCE_BYTES;
        AtomicInteger consumed = new AtomicInteger();
        var oversized = unknownLength(new byte[limit + 100_000], consumed);
        assertThatThrownBy(() -> controller.submitCarlaResult(1, oversized, user)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(413));
        assertThat(consumed.get()).isEqualTo(limit + 1);
        verify(runs, never()).submitCarlaResultBytesFromUi(anyLong(), anyLong(), anyLong(), any());
        byte[] allowed = new byte[limit];
        when(runs.submitCarlaResultBytesFromUi(9, 1, 7, allowed)).thenReturn(Map.of("ok", true));
        assertThat(controller.submitCarlaResult(1, unknownLength(allowed, new AtomicInteger()), user)).containsEntry("ok", true);
        verify(runs).submitCarlaResultBytesFromUi(9, 1, 7, allowed);
    }

    private static MockHttpServletRequest unknownLength(byte[] body, AtomicInteger consumed) {
        return new MockHttpServletRequest() {
            @Override public long getContentLengthLong() { return -1; }
            @Override public ServletInputStream getInputStream() {
                var stream = new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    @Override public int read() { int result = stream.read(); if (result >= 0) consumed.incrementAndGet(); return result; }
                    @Override public int read(byte[] bytes, int offset, int length) { int count = stream.read(bytes, offset, length); if (count > 0) consumed.addAndGet(count); return count; }
                    @Override public boolean isFinished() { return stream.available() == 0; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                };
            }
        };
    }
}
