package com.vsos.backend.service.workspace;

import com.vsos.backend.dto.workspace.WorkspaceDtos.ProjectRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.ReportItem;
import com.vsos.backend.dto.workspace.WorkspaceDtos.TaskRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.UserRef;
import com.vsos.backend.dto.workspace.WorkspaceDtos.WorkspaceSummary;
import com.vsos.backend.repository.workspace.WorkspaceReportRepository;
import com.vsos.backend.repository.workspace.WorkspaceRepository;
import com.vsos.backend.common.Vs.InvalidRequestException;
import com.vsos.backend.common.Vs.NotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import com.vsos.backend.service.notification.NotificationService;

/**
 * Luật duyệt báo cáo (M8, M9): chỉ báo cáo SUBMITTED duyệt được và chỉ một lần; từ chối phải có nhận xét; người duyệt sau trong một cuộc
 * đua nhận lỗi; workspace người khác 404; workspace lưu trữ chỉ xem.
 */
class WorkspaceReportServiceTest {

    private static final long MANAGER = 5L;
    private static final long WS = 10L;
    private static final long REPORT = 50L;

    private WorkspaceRepository workspaceRepo;
    private WorkspaceReportRepository reports;
    private WorkspaceReportService service;
    private NotificationService notifications;

    @BeforeEach
    void setUp() {
        workspaceRepo = mock(WorkspaceRepository.class);
        reports = mock(WorkspaceReportRepository.class);
        notifications = mock(NotificationService.class);
        service = new WorkspaceReportService(new WorkspaceService(workspaceRepo, notifications, mock(WorkspaceChatHub.class)), reports, notifications);
        when(workspaceRepo.find(WS)).thenReturn(workspace("ACTIVE"));
        when(workspaceRepo.lockActiveWorkspace(WS)).thenReturn(true);
        when(reports.find(WS, REPORT)).thenReturn(report("SUBMITTED"));
        when(reports.decide(anyLong(), anyString(), anyLong(), any(), any())).thenReturn(true);
        when(reports.completeTaskForApprovedReport(anyLong(), anyLong())).thenReturn(true);
    }

    private static WorkspaceSummary workspace(String status) {
        return new WorkspaceSummary(WS, "AEB Pedestrian", null, status, new UserRef(MANAGER, "Quản Lý", "m@example.com"), 1, 1, 1,
                LocalDateTime.now());
    }

    private static ReportItem report(String status) {
        return new ReportItem(REPORT, new ProjectRef(2L, "VF9"), null, new UserRef(20L, "Kỹ Sư", "e@example.com"), "Tuần 43", "Đã chạy PX2",
                null, status, null, null, null, LocalDateTime.now());
    }

    private static ReportItem taskReport(String status) {
        return new ReportItem(REPORT, new ProjectRef(2L, "VF9"), new TaskRef(9L, "Kiểm thử"),
                new UserRef(20L, "Kỹ Sư", "e@example.com"), "Tuần 43", "Đã chạy PX2",
                null, status, null, null, null, LocalDateTime.now());
    }

    @Test
    void approvingLinkedReportCompletesTaskOnlyAfterDecisionSucceeds() {
        when(reports.find(WS, REPORT)).thenReturn(taskReport("SUBMITTED"));
        service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null);
        var order = org.mockito.Mockito.inOrder(reports);
        order.verify(reports).decide(eq(REPORT), eq("APPROVED"), eq(MANAGER), isNull(), any());
        order.verify(reports).completeTaskForApprovedReport(WS, REPORT);
    }

    @Test
    void rejectedAndUnlinkedReportsDoNotCompleteTask() {
        when(reports.find(WS, REPORT)).thenReturn(taskReport("SUBMITTED"));
        service.decide(MANAGER, "MANAGER", WS, REPORT, "REJECTED", "Cần bổ sung");
        when(reports.find(WS, REPORT)).thenReturn(report("SUBMITTED"));
        service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null);
        verify(reports, never()).completeTaskForApprovedReport(anyLong(), anyLong());
    }

    @Test
    void failureToCompleteTaskAbortsApprovalBeforeNotification() {
        when(reports.find(WS, REPORT)).thenReturn(taskReport("SUBMITTED"));
        doThrow(new IllegalStateException("task update failed")).when(reports).completeTaskForApprovedReport(WS, REPORT);
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(notifications);
    }

    @Test
    void reassignedTaskCannotBeCompletedByAnEarlierAssigneesReport() {
        when(reports.find(WS, REPORT)).thenReturn(taskReport("SUBMITTED"));
        when(reports.completeTaskForApprovedReport(WS, REPORT)).thenReturn(false);
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("đổi người nhận");
        verifyNoInteractions(notifications);
    }

    @Test
    void approvesWithAnOptionalTrimmedNoteAndRecordsTheReviewer() {
        service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", "  tốt  ");
        verify(reports).decide(eq(REPORT), eq("APPROVED"), eq(MANAGER), eq("tốt"), any());

        service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", "   ");
        verify(reports).decide(eq(REPORT), eq("APPROVED"), eq(MANAGER), isNull(), any());
    }

    @Test
    void rejectingNeedsANote() {
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "REJECTED", " ")).hasMessageContaining("nhận xét");
        service.decide(MANAGER, "MANAGER", WS, REPORT, "REJECTED", "Thiếu số liệu ca an toàn");
        verify(reports).decide(eq(REPORT), eq("REJECTED"), eq(MANAGER), eq("Thiếu số liệu ca an toàn"), any());
        // Người nộp được báo kết quả kèm nhận xét.
        verify(notifications).notify(eq(20L), eq(MANAGER), eq(WS), eq("SYSTEM"), eq("Báo cáo “Tuần 43” bị từ chối"),
                contains("Thiếu số liệu ca an toàn"), eq("REPORT"), eq(REPORT));
    }

    @Test
    void unknownDecisionIsRefused() {
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "SUBMITTED", "x")).hasMessageContaining("Quyết định");
        verify(reports, never()).decide(anyLong(), anyString(), anyLong(), any(), any());
    }

    @Test
    void aDecidedReportIsFinal() {
        for (String status : new String[]{"APPROVED", "REJECTED"}) {
            when(reports.find(WS, REPORT)).thenReturn(report(status));
            assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null)).hasMessageContaining("đã được duyệt");
        }
        verify(reports, never()).decide(anyLong(), anyString(), anyLong(), any(), any());
    }

    @Test
    void theSecondReviewerInARaceGetsAnErrorInsteadOfOverwriting() {
        when(reports.decide(anyLong(), anyString(), anyLong(), any(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null))
                .isInstanceOf(InvalidRequestException.class).hasMessageContaining("người khác duyệt");
        verify(reports, never()).completeTaskForApprovedReport(anyLong(), anyLong());
        verifyNoInteractions(notifications);
    }

    @Test
    void reportOutsideTheWorkspaceIsNotFound() {
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, 99L, "APPROVED", null)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void anotherManagersWorkspaceIsNotFoundAndArchivedIsReadOnly() {
        assertThatThrownBy(() -> service.list(6L, WS, null, null)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.decide(6L, "MANAGER", WS, REPORT, "APPROVED", null)).isInstanceOf(NotFoundException.class);

        when(workspaceRepo.find(WS)).thenReturn(workspace("ARCHIVED"));
        assertThatThrownBy(() -> service.decide(MANAGER, "MANAGER", WS, REPORT, "APPROVED", null)).hasMessageContaining("lưu trữ");
        service.list(MANAGER, WS, null, null);
        verify(reports).list(WS, null, null);
    }

    @Test
    void listValidatesAndPassesFilters() {
        service.list(MANAGER, WS, "SUBMITTED", 2L);
        verify(reports).list(WS, "SUBMITTED", 2L);
        assertThatThrownBy(() -> service.list(MANAGER, WS, "DRAFT", null)).hasMessageContaining("Trạng thái");
    }

    @Test
    void membersOnlySeeTheirOwnReportsAndOutsidersSeeNothing() {
        when(reports.list(WS, null, null)).thenReturn(List.of(report("SUBMITTED")));
        when(workspaceRepo.isMember(WS, 20L)).thenReturn(true);
        when(workspaceRepo.isMember(WS, 21L)).thenReturn(true);
        assertThat(service.list(MANAGER, WS, null, null)).hasSize(1);
        assertThat(service.list(20L, WS, null, null)).hasSize(1);
        assertThat(service.list(21L, WS, null, null)).isEmpty();
        assertThatThrownBy(() -> service.list(1L, WS, null, null)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void reportDetailIsOnlyForTheSubmitterAndTheReceivingManager() {
        when(reports.workspaceOf(REPORT)).thenReturn(WS);
        when(reports.findById(REPORT)).thenReturn(report("SUBMITTED"));
        when(workspaceRepo.isMember(WS, 20L)).thenReturn(true);
        when(workspaceRepo.isMember(WS, 21L)).thenReturn(true);
        assertThat(service.getReport(20L, REPORT).id()).isEqualTo(REPORT);
        assertThat(service.getReport(MANAGER, REPORT).id()).isEqualTo(REPORT);
        assertThatThrownBy(() -> service.getReport(21L, REPORT)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.getReport(1L, REPORT)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.getReport(20L, 99L)).isInstanceOf(NotFoundException.class);
    }
}
