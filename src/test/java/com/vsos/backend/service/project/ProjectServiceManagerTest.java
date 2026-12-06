package com.vsos.backend.service.project;

import com.vsos.backend.dto.project.ProjectDtos.ProjectRequest;
import com.vsos.backend.exception.project.ProjectError;
import com.vsos.backend.exception.project.ProjectException;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.project.ProjectRepository;
import com.vsos.backend.repository.regression.RegressionRepository;
import com.vsos.backend.service.simulation.RunService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProjectServiceManagerTest {
    private ProjectRepository repo;
    private ProjectService service;
    private com.vsos.backend.service.notification.NotificationService notifications;
    @BeforeEach void setup() {
        repo = mock(ProjectRepository.class);
        notifications = mock(com.vsos.backend.service.notification.NotificationService.class);
        service = new ProjectService(repo, mock(RunService.class), mock(RegressionRepository.class), mock(ProjectLocalCleanup.class), notifications);
        when(repo.lockActiveManagedWorkspace(5, 6)).thenReturn(true);
        when(repo.workspaceInfo(6)).thenReturn(new Row(Map.of("name", "Lab", "manager_name", "Quản Lý")));
        when(repo.lockProject(9)).thenReturn(new Row(Map.of("id", 9L, "workspace_id", 6L)));
        when(repo.find(9)).thenReturn(project("ACTIVE", 0, 0));
        var journey = new HashMap<String, Object>(Map.of("rounds", 1L, "candidates", 0L, "families", 0L, "datasets", 0L,
                "optimizations", 0L, "optimizations_running", 0L, "regressions_running", 0L, "regressions_completed", 0L));
        journey.put("baseline_id", null); journey.put("baseline_label", null); journey.put("last_activity_at", null);
        when(repo.journeySummary(9)).thenReturn(new Row(journey));
    }
    private Row project(String status, long runCount, long running) {
        return new Row(Map.of("id", 9L, "workspace_id", 6L, "created_by_user_id", 22L, "name", "Old project",
                "status", status, "carla_vehicle_model_id", 1L, "run_count", runCount, "running_work", running,
                "family_count", 0L, "regression_count", 0L));
    }
    @Test void managerCanUpdateProjectCreatedByAnotherUser() {
        service.updateManaged(5, 6, 9, new ProjectRequest("Renamed", "Description", null));
        verify(repo).update(eq(9L), eq("Renamed"), eq("Description"), eq(1L), any());
        verify(repo).existingNameInWorkspace(6, "Renamed", 9);
    }
    @Test void managerCannotChangeAnotherWorkspaceOrItsProject() {
        assertThatThrownBy(() -> service.updateManaged(8, 6, 9, new ProjectRequest("X", null, null)))
                .isInstanceOfSatisfying(ProjectException.class, e -> assertThat(e.getError()).isEqualTo(ProjectError.WORKSPACE_NOT_MANAGER));
        when(repo.lockProject(9)).thenReturn(new Row(Map.of("id", 9L, "workspace_id", 99L)));
        assertThatThrownBy(() -> service.updateManaged(5, 6, 9, new ProjectRequest("X", null, null)))
                .isInstanceOfSatisfying(ProjectException.class, e -> assertThat(e.getError()).isEqualTo(ProjectError.PROJECT_NOT_FOUND));
        verify(repo, never()).update(anyLong(), anyString(), any(), any(), any());
    }
    @Test void runningWorkAndVehicleHistoryProtectProject() {
        when(repo.find(9)).thenReturn(project("ACTIVE", 1, 1));
        when(repo.supportedVehicle(2L)).thenReturn(2L);
        assertThatThrownBy(() -> service.updateManaged(5, 6, 9, new ProjectRequest(null, null, 2L)))
                .isInstanceOfSatisfying(ProjectException.class, e -> assertThat(e.getError()).isEqualTo(ProjectError.VEHICLE_LOCKED));
        assertThatThrownBy(() -> service.setManagedStatus(5, 6, 9, true))
                .isInstanceOfSatisfying(ProjectException.class, e -> assertThat(e.getError()).isEqualTo(ProjectError.PROJECT_BUSY));
        verify(repo, never()).setStatus(anyLong(), anyString(), any());
    }

    // --- Thành viên project (ADR-082): danh sách phân công, tách khỏi số thành viên workspace ---

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ProjectError expected) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ProjectException.class, e -> assertThat(e.getError()).isEqualTo(expected));
    }

    @Test void managerAddsOnlyWorkspaceMembersAndDedupesIds() {
        when(repo.lockActiveWorkspaceMemberAccount(6, 3)).thenReturn(true);
        when(repo.lockActiveWorkspaceMemberAccount(6, 4)).thenReturn(true);
        service.addManagedMembers(5, 6, 9, java.util.Arrays.asList(4L, 3L, 4L, null));
        verify(repo).addProjectMember(9, 6, 3, 5);
        verify(repo).addProjectMember(9, 6, 4, 5);
        verify(repo, times(2)).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void nothingIsAddedWhenOneAccountIsNotInTheWorkspace() {
        when(repo.lockActiveWorkspaceMemberAccount(6, 3)).thenReturn(true);
        when(repo.lockActiveWorkspaceMemberAccount(6, 4)).thenReturn(false);
        assertError(() -> service.addManagedMembers(5, 6, 9, java.util.List.of(3L, 4L)), ProjectError.MEMBER_NOT_IN_WORKSPACE);
        verify(repo, never()).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void memberChangesNeedAnActiveProjectManagedByTheCaller() {
        assertError(() -> service.addManagedMembers(5, 6, 9, null), ProjectError.MEMBER_IDS_REQUIRED);
        assertError(() -> service.addManagedMembers(5, 6, 9, java.util.List.of()), ProjectError.MEMBER_IDS_REQUIRED);
        assertError(() -> service.addManagedMembers(8, 6, 9, java.util.List.of(3L)), ProjectError.WORKSPACE_NOT_MANAGER);
        assertError(() -> service.viewMembers(8, "MANAGER", 6, 9), ProjectError.WORKSPACE_NOT_MANAGER);
        when(repo.find(9)).thenReturn(project("ARCHIVED", 0, 0));
        assertError(() -> service.addManagedMembers(5, 6, 9, java.util.List.of(3L)), ProjectError.PROJECT_ARCHIVED);
        assertError(() -> service.removeManagedMember(5, 6, 9, 3, 0), ProjectError.PROJECT_ARCHIVED);
        verify(repo, never()).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
        verify(repo, never()).removeProjectMember(anyLong(), anyLong());
        assertThatCode(() -> service.viewMembers(5, "MANAGER", 6, 9)).doesNotThrowAnyException();
    }

    @Test void tooManyIdsAreRejectedAndRemovingAStrangerIsNotFound() {
        var many = java.util.stream.LongStream.rangeClosed(1, ProjectService.MEMBERS_PER_ADD_MAX + 1).boxed().toList();
        assertError(() -> service.addManagedMembers(5, 6, 9, many), ProjectError.MEMBER_IDS_TOO_MANY);
        assertError(() -> service.removeManagedMember(5, 6, 9, 3, 0), ProjectError.PROJECT_MEMBER_NOT_FOUND);
        when(repo.isProjectMember(9, 4)).thenReturn(true);
        assertThatCode(() -> service.removeManagedMember(5, 6, 9, 4, 0)).doesNotThrowAnyException();
    }

    // --- Thông báo thành viên project và xem chỉ đọc cho thành viên workspace ---

    @Test void onlyNewlyAddedMembersAreNotifiedWithLinkToTheProject() {
        when(repo.lockActiveWorkspaceMemberAccount(eq(6L), anyLong())).thenReturn(true);
        when(repo.addProjectMember(9, 6, 3, 5)).thenReturn(true);
        when(repo.addProjectMember(9, 6, 4, 5)).thenReturn(false); // đã ở trong project: không báo lại
        when(repo.workspaceInfo(6)).thenReturn(new Row(Map.of("name", "Lab", "manager_name", "Quản Lý")));
        service.addManagedMembers(5, 6, 9, java.util.List.of(3L, 4L));
        verify(notifications).notify(eq(3L), eq(5L), eq(6L), eq("MEMBER_ADDED"), contains("Old project"), contains("Quản Lý"), eq("PROJECT"), eq(9L));
        verify(notifications, times(1)).notify(anyLong(), anyLong(), any(), anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test void removedMemberIsNotifiedAndNothingIsSentWhenNobodyWasRemoved() {
        when(repo.workspaceInfo(6)).thenReturn(new Row(Map.of("name", "Lab", "manager_name", "Quản Lý")));
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        service.removeManagedMember(5, 6, 9, 3, 0);
        verify(notifications).notify(eq(3L), eq(5L), eq(6L), eq("SYSTEM"), contains("không còn"), contains("Lab"), eq("PROJECT"), eq(9L));
        assertError(() -> service.removeManagedMember(5, 6, 9, 4, 0), ProjectError.PROJECT_MEMBER_NOT_FOUND);
        verify(notifications, times(1)).notify(anyLong(), anyLong(), any(), anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test void workspaceMemberCanViewProjectReadOnlyButStrangersGetNotFound() {
        when(repo.isWorkspaceMember(6, 3)).thenReturn(true);
        assertThatCode(() -> service.viewProject(3, "ENGINEER", 6, 9)).doesNotThrowAnyException();
        var members = service.viewMembers(3, "REVIEWER", 6, 9);
        assertThat(members.candidates()).isEmpty();
        verify(repo, never()).memberCandidates(anyLong(), anyLong());
        verify(repo, never()).lockProject(anyLong()); // chỉ đọc: không khoá dòng project
        assertError(() -> service.viewProject(77, "ENGINEER", 6, 9), ProjectError.PROJECT_NOT_FOUND);
        when(repo.find(9)).thenReturn(new Row(Map.of("id", 9L, "workspace_id", 99L, "created_by_user_id", 22L, "name", "X",
                "status", "ACTIVE", "run_count", 0L, "running_work", 0L, "family_count", 0L, "regression_count", 0L)));
        assertError(() -> service.viewProject(3, "ENGINEER", 6, 9), ProjectError.PROJECT_NOT_FOUND);
    }

    // --- ADR-083: giao task có project thì người nhận tự thành thành viên project ---

    @Test void assigningATaskAddsAndNotifiesAPersonNotYetInTheProject() {
        when(repo.isProjectMember(9, 3)).thenReturn(false);
        when(repo.addProjectMember(9, 6, 3, 5)).thenReturn(true);
        assertThat(service.ensureTaskAssigneeIsMember(5, 6, 9, 3)).isTrue();
        verify(notifications).notify(eq(3L), eq(5L), eq(6L), eq("MEMBER_ADDED"), contains("Old project"), contains("Lab"), eq("PROJECT"), eq(9L));
    }

    @Test void anExistingProjectMemberIsLeftAloneAndNotNotified() {
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        assertThat(service.ensureTaskAssigneeIsMember(5, 6, 9, 3)).isFalse();
        verify(repo, never()).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
        verify(notifications, never()).notify(anyLong(), anyLong(), any(), anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test void anArchivedProjectRefusesNewMembersButKeepsExistingOnes() {
        when(repo.find(9)).thenReturn(project("ARCHIVED", 0, 0));
        when(repo.isProjectMember(9, 4)).thenReturn(true);
        assertThat(service.ensureTaskAssigneeIsMember(5, 6, 9, 4)).isFalse();
        when(repo.isProjectMember(9, 3)).thenReturn(false);
        assertError(() -> service.ensureTaskAssigneeIsMember(5, 6, 9, 3), ProjectError.PROJECT_ARCHIVED);
        verify(repo, never()).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test void aProjectOfAnotherWorkspaceIsNotFoundWhenAssigningATask() {
        when(repo.lockProject(9)).thenReturn(new Row(Map.of("id", 9L, "workspace_id", 99L)));
        assertError(() -> service.ensureTaskAssigneeIsMember(5, 6, 9, 3), ProjectError.PROJECT_NOT_FOUND);
        verify(repo, never()).addProjectMember(anyLong(), anyLong(), anyLong(), anyLong());
    }

    // --- ADR-084: gỡ thành viên còn task chưa xong → Manager xem rồi xác nhận, task về chưa giao ai ---

    private static Row openTask(long id, String title, String status, int progress) {
        var m = new java.util.HashMap<String, Object>();
        m.put("id", id); m.put("title", title); m.put("status", status); m.put("priority", "HIGH"); m.put("progress_pct", (long) progress);
        m.put("due_date", java.time.LocalDate.of(2026, 12, 20)); m.put("overdue", false); m.put("started_at", java.time.LocalDateTime.of(2026, 12, 1, 8, 0));
        return new Row(m);
    }

    @Test void managerSeesTheOpenTasksOfAMemberBeforeRemovingThem() {
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        when(repo.openTasksOf(9, 3, false)).thenReturn(java.util.List.of(openTask(70, "Chạy baseline", "IN_PROGRESS", 40), openTask(71, "Viết báo cáo", "REVIEW", 90)));
        var tasks = service.memberOpenTasks(5, 6, 9, 3);
        assertThat(tasks).extracting("title").containsExactly("Chạy baseline", "Viết báo cáo");
        assertThat(tasks).extracting("progressPct").containsExactly(40, 90);
        assertThat(tasks.get(0).startedAt()).isNotNull();
        verify(repo, never()).removeProjectMember(anyLong(), anyLong());
        assertError(() -> service.memberOpenTasks(5, 6, 9, 77), ProjectError.PROJECT_MEMBER_NOT_FOUND);
        assertError(() -> service.memberOpenTasks(8, 6, 9, 3), ProjectError.WORKSPACE_NOT_MANAGER);
    }

    @Test void removalWithOpenTasksNeedsTheExactConfirmationAndOtherwiseChangesNothing() {
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        when(repo.openTasksOf(9, 3, true)).thenReturn(java.util.List.of(openTask(70, "Chạy baseline", "IN_PROGRESS", 40), openTask(71, "Viết báo cáo", "REVIEW", 90)));
        assertError(() -> service.removeManagedMember(5, 6, 9, 3, 0), ProjectError.MEMBER_OPEN_TASKS_UNCONFIRMED);
        assertError(() -> service.removeManagedMember(5, 6, 9, 3, 1), ProjectError.MEMBER_OPEN_TASKS_UNCONFIRMED);
        verify(repo, never()).removeProjectMember(anyLong(), anyLong());
        verify(repo, never()).unassignOpenTasksOf(anyLong(), anyLong());
        verify(notifications, never()).notify(anyLong(), anyLong(), any(), anyString(), anyString(), anyString(), anyString(), any());
    }

    @Test void confirmedRemovalUnassignsTheOpenTasksAndTellsThePerson() {
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        when(repo.openTasksOf(9, 3, true)).thenReturn(java.util.List.of(openTask(70, "Chạy baseline", "IN_PROGRESS", 40), openTask(71, "Viết báo cáo", "REVIEW", 90)));
        when(repo.unassignOpenTasksOf(9, 3)).thenReturn(2);
        service.removeManagedMember(5, 6, 9, 3, 2);
        var order = org.mockito.Mockito.inOrder(repo, notifications);
        order.verify(repo).removeProjectMember(9, 3);
        order.verify(repo).unassignOpenTasksOf(9, 3);
        order.verify(notifications).notify(eq(3L), eq(5L), eq(6L), eq("SYSTEM"), contains("không còn"), contains("2 task chưa xong"), eq("PROJECT"), eq(9L));
    }

    @Test void memberWithoutOpenTasksIsRemovedWithoutTouchingAnyTask() {
        when(repo.isProjectMember(9, 3)).thenReturn(true);
        service.removeManagedMember(5, 6, 9, 3, 0);
        verify(repo).removeProjectMember(9, 3);
        verify(repo, never()).unassignOpenTasksOf(anyLong(), anyLong());
    }
}
