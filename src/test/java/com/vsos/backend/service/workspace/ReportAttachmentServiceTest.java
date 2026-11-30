package com.vsos.backend.service.workspace;

import com.vsos.backend.common.Vs.NotFoundException;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.workspace.WorkspaceReportRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportAttachmentServiceTest {
    @Test
    void requiresReportAccessBeforeReadingTheFile() {
        var reports = mock(WorkspaceReportService.class);
        var repository = mock(WorkspaceReportRepository.class);
        var service = new ReportAttachmentService(reports, repository);
        doThrow(new NotFoundException("báo cáo")).when(reports).getReport(9L, 42L);
        assertThatThrownBy(() -> service.download(9L, 42L)).isInstanceOf(NotFoundException.class);
        verify(repository, never()).attachment(anyLong());
        var row = new Row(Map.of("file_name", "proof.txt", "content", new byte[]{1}));
        when(repository.attachment(42L)).thenReturn(row);
        assertThat(service.download(8L, 42L)).isSameAs(row);
        verify(reports).getReport(8L, 42L);
        assertThatThrownBy(() -> service.download(8L, 99L)).isInstanceOf(NotFoundException.class);
    }
}
