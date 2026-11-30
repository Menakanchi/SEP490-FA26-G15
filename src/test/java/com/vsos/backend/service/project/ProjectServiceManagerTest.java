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
    @BeforeEach void setup() {
        repo = mock(ProjectRepository.class);
        service = new ProjectService(repo, mock(RunService.class), mock(RegressionRepository.class), mock(ProjectLocalCleanup.class));
        when(repo.lockActiveManagedWorkspace(5, 6)).thenReturn(true);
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
}
