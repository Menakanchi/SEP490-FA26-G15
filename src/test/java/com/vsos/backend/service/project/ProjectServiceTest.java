package com.vsos.backend.service.project;

import com.vsos.backend.dto.project.ProjectDtos.AdoptRequest;
import com.vsos.backend.dto.project.ProjectDtos.JourneyCounts;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStatus;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStep;
import com.vsos.backend.dto.project.ProjectDtos.JourneyStepKey;
import com.vsos.backend.dto.project.ProjectDtos.ProjectItem;
import com.vsos.backend.dto.project.ProjectDtos.ProjectJourney;
import com.vsos.backend.dto.project.ProjectDtos.ProjectList;
import com.vsos.backend.dto.project.ProjectDtos.ProjectRequest;
import com.vsos.backend.dto.project.ProjectDtos.VehicleOption;
import com.vsos.backend.dto.regression.RegressionRecords.RegressionTestRow;
import com.vsos.backend.exception.project.ProjectError;
import com.vsos.backend.exception.project.ProjectException;
import com.vsos.backend.common.Vs;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.repository.project.ProjectRepository;
import com.vsos.backend.repository.regression.RegressionRepository;
import com.vsos.backend.service.simulation.RunService;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.DONE;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.FAILED;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.RUNNING;
import static com.vsos.backend.dto.project.ProjectDtos.JourneyStatus.TODO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectServiceTest {

    private static final long OWNER = 7L;
    private static final long PROJECT = 21L;
    private static final long VEHICLE = 1L;
    private static final long BASELINE = 5L;
    private static final long CANDIDATE = 6L;
    private static final long TEST = 31L;
    private static final String SIMULATOR = "vehicsim-kinematic-1.0";

    private ProjectRepository projects;
    private RunService runs;
    private RegressionRepository regressions;
    private ProjectLocalCleanup cleanup;
    private ProjectService service;

    @BeforeEach
    void setUp() {
        projects = mock(ProjectRepository.class);
        runs = mock(RunService.class);
        regressions = mock(RegressionRepository.class);
        cleanup = mock(ProjectLocalCleanup.class);
        service = new ProjectService(projects, runs, regressions, cleanup, mock(com.vsos.backend.service.notification.NotificationService.class));
        when(cleanup.storageIdForWrite()).thenReturn("fixture-storage");
        when(projects.delete(anyLong(), anyLong(), anyString(), anyString()))
                .thenAnswer(call -> projects.runIds(call.getArgument(0)));
        when(cleanup.clean(anyLong(), anyString())).thenAnswer(call -> {
            try {
                org.springframework.util.FileSystemUtils.deleteRecursively(runs.runDir(call.getArgument(0)));
                return true;
            } catch (java.io.IOException | RuntimeException e) { return false; }
        });
        when(runs.configuredSimulator()).thenReturn(SIMULATOR);
        when(projects.supportedVehicle(isNull())).thenReturn(VEHICLE);
        when(projects.supportedVehicle(VEHICLE)).thenReturn(VEHICLE);
        when(projects.journeySummary(anyLong())).thenReturn(summary());
    }

    private static Row project(String status, Object... overrides) {
        Map<String, Object> values = new HashMap<>(Map.of("id", PROJECT, "name", "Thử AEB", "status", status,
                "created_by_user_id", OWNER, "carla_vehicle_model_id", VEHICLE, "vehicle_name", "Audi e-tron",
                "family_count", 2, "run_count", 0, "regression_count", 1, "running_work", 0));
        values.put("created_date", LocalDateTime.of(2026, 10, 31, 9, 0));
        values.put("updated_at", LocalDateTime.of(2026, 10, 31, 9, 0));
        for (int i = 0; i < overrides.length; i += 2) {
            values.put((String) overrides[i], overrides[i + 1]);
        }
        return new Row(values);
    }

    private Row given(Row row) {
        when(projects.find(row.lng("id"))).thenReturn(row);
        return row;
    }

    private static void assertError(ThrowingCallable call, ProjectError error, String detail) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ProjectException.class, e -> {
            assertThat(e.getError()).isEqualTo(error);
            assertThat(e.getMessage()).isEqualTo(detail);
        });
    }

    @Test
    void createsAPersonalProjectWithTheDefaultVehicle() {
        when(projects.insert(eq("Thử AEB"), isNull(), eq(OWNER), eq(VEHICLE), any())).thenReturn(PROJECT);
        given(project("ACTIVE"));

        ProjectItem created = service.create(OWNER, new ProjectRequest("  Thử AEB  ", "   ", null));

        assertThat(created.id()).isEqualTo(PROJECT);
        assertThat(created.vehicleName()).isEqualTo("Audi e-tron");
        assertThat(created.hasRunningWork()).isFalse();
    }

    @Test
    void namesAreCheckedBeforeAnythingIsWritten() {
        when(projects.existingName(OWNER, "thử aeb", 0)).thenReturn("Thử AEB");
        when(projects.supportedVehicle(99L)).thenReturn(null);

        assertError(() -> service.create(OWNER, new ProjectRequest(" ", null, null)), ProjectError.NAME_REQUIRED,
                "Tên project không được để trống.");
        assertError(() -> service.create(OWNER, new ProjectRequest("x".repeat(151), null, null)), ProjectError.NAME_TOO_LONG,
                "Tên project tối đa 150 ký tự (đang có 151).");
        assertError(() -> service.create(OWNER, new ProjectRequest("a\u0007b", null, null)), ProjectError.NAME_INVALID,
                "Tên project không được chứa ký tự điều khiển.");
        assertError(() -> service.create(OWNER, new ProjectRequest("thử aeb", null, null)), ProjectError.NAME_DUPLICATE,
                "Bạn đã có project tên “Thử AEB”. Hãy chọn tên khác.");
        assertError(() -> service.create(OWNER, new ProjectRequest("Mới", "m".repeat(2001), null)), ProjectError.DESCRIPTION_TOO_LONG,
                "Mô tả tối đa 2000 ký tự (đang có 2001).");
        assertError(() -> service.create(OWNER, new ProjectRequest("Mới", null, 99L)), ProjectError.VEHICLE_NOT_FOUND,
                "Xe #99 không có trong danh mục hoặc chưa được hỗ trợ.");
        verify(projects, never()).insert(anyString(), any(), anyLong(), anyLong(), any());
    }

    @Test
    void theListIsPagedPerStatusAndSearchedByName() {
        when(projects.pagePersonal(OWNER, "ARCHIVED", "aeb", 9, 18)).thenReturn(List.of(project("ARCHIVED")));
        when(projects.countPersonal(OWNER, "ARCHIVED", "aeb")).thenReturn(19);
        when(projects.countPersonal(OWNER, "ACTIVE", "aeb")).thenReturn(4);

        ProjectList list = service.list(OWNER, "ARCHIVED", "  aeb ", 3, 9);

        assertThat(list.items()).extracting(ProjectItem::id).containsExactly(PROJECT);
        assertThat(list.total()).isEqualTo(19);
        assertThat(list.activeCount()).isEqualTo(4);
        assertThat(list.archivedCount()).isEqualTo(19);
        assertThatThrownBy(() -> service.list(OWNER, "DELETED", "", 1, 9)).isInstanceOf(Vs.InvalidRequestException.class);
        assertThatThrownBy(() -> service.list(OWNER, "ACTIVE", "", 0, 9)).isInstanceOf(Vs.InvalidRequestException.class);
        assertThatThrownBy(() -> service.list(OWNER, "ACTIVE", "", 1, ProjectService.PAGE_SIZE_MAX + 1)).isInstanceOf(Vs.InvalidRequestException.class);
    }

    @Test
    void engineerListsProjectsAccessibleThroughWorkspaceMembership() {
        when(projects.pageAccessibleToEngineer(OWNER, "ACTIVE", "", 9, 0)).thenReturn(List.of(project("ACTIVE")));
        when(projects.countAccessibleToEngineer(OWNER, "ACTIVE", "")).thenReturn(1);
        when(projects.countAccessibleToEngineer(OWNER, "ARCHIVED", "")).thenReturn(0);

        ProjectList list = service.list(OWNER, true, "ACTIVE", "", 1, 9);

        assertThat(list.items()).extracting(ProjectItem::id).containsExactly(PROJECT);
        assertThat(list.activeCount()).isEqualTo(1);
        verify(projects, never()).pagePersonal(anyLong(), anyString(), anyString(), anyInt(), anyInt());
    }

    @Test
    void thereIsNoLimitOnHowManyProjectsAreActive() {
        when(projects.insert(eq("Thêm"), isNull(), eq(OWNER), eq(VEHICLE), any())).thenReturn(PROJECT);
        given(project("ACTIVE"));

        service.create(OWNER, new ProjectRequest("Thêm", null, null));

        given(project("ARCHIVED"));
        service.unarchive(OWNER, PROJECT);
        verify(projects).setStatus(eq(PROJECT), eq("ACTIVE"), any());
    }

    @Test
    void onlyTheOwnerReachesAPersonalProject() {
        given(project("ACTIVE", "created_by_user_id", 8L));
        given(project("ACTIVE", "id", 22L, "workspace_id", 1L));

        assertError(() -> service.get(OWNER, 404L), ProjectError.PROJECT_NOT_FOUND, "Không tìm thấy project #404.");
        assertError(() -> service.get(OWNER, PROJECT), ProjectError.PROJECT_NOT_YOURS,
                "Project #21 không phải project cá nhân của bạn.");
        assertError(() -> service.get(OWNER, 22L), ProjectError.PROJECT_NOT_YOURS, "Project #22 không phải project cá nhân của bạn.");
    }

    @Test
    void theVehicleIsLockedOnceTheProjectHasRuns() {
        given(project("ACTIVE", "run_count", 4));
        when(projects.supportedVehicle(2L)).thenReturn(2L);

        assertError(() -> service.update(OWNER, PROJECT, new ProjectRequest(null, null, 2L)), ProjectError.VEHICLE_LOCKED,
                "Project đã có 4 lượt chạy bằng Audi e-tron nên không đổi được xe. Tạo project mới để thử xe khác.");

        service.update(OWNER, PROJECT, new ProjectRequest("Tên mới", null, VEHICLE));
        verify(projects).update(eq(PROJECT), eq("Tên mới"), isNull(), eq(VEHICLE), any());
    }

    @Test
    void archiveAndUnarchiveMoveBetweenTheTwoStates() {
        given(project("ACTIVE"));
        service.archive(OWNER, PROJECT);
        verify(projects).setStatus(eq(PROJECT), eq("ARCHIVED"), any());
        assertError(() -> service.unarchive(OWNER, PROJECT), ProjectError.NOT_ARCHIVED,
                "Project “Thử AEB” đang hoạt động, không cần bỏ lưu trữ.");

        given(project("ARCHIVED"));
        service.unarchive(OWNER, PROJECT);
        verify(projects).setStatus(eq(PROJECT), eq("ACTIVE"), any());
        assertError(() -> service.archive(OWNER, PROJECT), ProjectError.ALREADY_ARCHIVED, "Project “Thử AEB” đã ở trạng thái lưu trữ.");
    }

    @Test
    void runningWorkBlocksArchiveAndDelete() {
        given(project("ACTIVE", "running_work", 2));
        String busy = "Project “Thử AEB” còn 2 việc đang chờ hoặc đang chạy. Đợi xong hoặc huỷ rồi thử lại.";

        assertError(() -> service.archive(OWNER, PROJECT), ProjectError.PROJECT_BUSY, busy);
        assertError(() -> service.delete(OWNER, PROJECT, "Thử AEB"), ProjectError.PROJECT_BUSY, busy);
        verify(projects, never()).delete(anyLong(), anyLong(), anyString(), anyString());
    }

    @Test
    void deleteNeedsTheExactNameThenRemovesRowsAndRunFolders(@TempDir Path data) throws Exception {
        given(project("ARCHIVED"));
        Path runDir = Files.createDirectories(data.resolve("runs/5/sensors"));
        when(projects.runIds(PROJECT)).thenReturn(List.of(5L));
        when(runs.runDir(5L)).thenReturn(runDir.getParent());

        assertError(() -> service.delete(OWNER, PROJECT, "thử aeb"), ProjectError.CONFIRM_NAME_MISMATCH,
                "Gõ đúng “Thử AEB” để xác nhận xoá vĩnh viễn.");
        verify(projects, never()).delete(anyLong(), anyLong(), anyString(), anyString());

        assertThat(service.delete(OWNER, PROJECT, " Thử AEB ")).isEmpty();

        verify(projects).delete(PROJECT, OWNER, " Thử AEB ", "fixture-storage");
        assertThat(runDir.getParent()).doesNotExist();
    }

    @Test
    void repositoryFailureKeepsAllLocalArtifacts(@TempDir Path data) throws Exception {
        given(project("ACTIVE"));
        Path own = Files.createDirectories(data.resolve("runs/5"));
        Path other = Files.createDirectories(data.resolve("runs/6"));
        Files.writeString(own.resolve("demo.txt"), "own");
        Files.writeString(other.resolve("demo.txt"), "other");
        when(projects.runIds(PROJECT)).thenReturn(List.of(5L));
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture failure"))
                .when(projects).delete(PROJECT, OWNER, "Thử AEB", "fixture-storage");

        assertThatThrownBy(() -> service.delete(OWNER, PROJECT, "Thử AEB"))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        assertThat(own.resolve("demo.txt")).hasContent("own");
        assertThat(other.resolve("demo.txt")).hasContent("other");
        verify(runs, never()).runDir(anyLong());
    }

    @Test
    void failureListingRunsDoesNotDeleteProject() {
        given(project("ACTIVE"));
        when(projects.runIds(PROJECT)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture failure"));

        assertThatThrownBy(() -> service.delete(OWNER, PROJECT, "Thử AEB"))
                .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
        verify(runs, never()).runDir(anyLong());
    }

    @Test
    void localArtifactDeletionFailureLeavesFileAfterDatabaseDeletion(@TempDir Path data) throws Exception {
        given(project("ACTIVE"));
        Path own = Files.createDirectories(data.resolve("run-5"));
        Path other = Files.createDirectories(data.resolve("run-6"));
        Files.writeString(own.resolve("demo.txt"), "own");
        Files.writeString(other.resolve("demo.txt"), "other");
        when(projects.runIds(PROJECT)).thenReturn(List.of(5L));
        when(runs.runDir(5L)).thenReturn(own);
        try (var files = org.mockito.Mockito.mockStatic(org.springframework.util.FileSystemUtils.class)) {
            files.when(() -> org.springframework.util.FileSystemUtils.deleteRecursively(own)).thenThrow(new java.io.IOException("fixture denied"));
            assertThat(service.delete(OWNER, PROJECT, "Thử AEB")).containsExactly(5L);
        }
        verify(projects).delete(PROJECT, OWNER, "Thử AEB", "fixture-storage");
        assertThat(own.resolve("demo.txt")).hasContent("own");
        assertThat(other.resolve("demo.txt")).hasContent("other");
    }

    @Test
    void localCleanupContinuesAndReportsEveryFailedRun(@TempDir Path data) throws Exception {
        given(project("ACTIVE"));
        Path first = data.resolve("run-5");
        Path second = data.resolve("run-7");
        Path third = data.resolve("run-8");
        when(projects.runIds(PROJECT)).thenReturn(List.of(5L, 7L, 8L));
        when(runs.runDir(5L)).thenReturn(first);
        when(runs.runDir(7L)).thenReturn(second);
        when(runs.runDir(8L)).thenReturn(third);
        try (var files = org.mockito.Mockito.mockStatic(org.springframework.util.FileSystemUtils.class)) {
            files.when(() -> org.springframework.util.FileSystemUtils.deleteRecursively(first)).thenThrow(new java.io.IOException("fixture denied"));
            files.when(() -> org.springframework.util.FileSystemUtils.deleteRecursively(second)).thenThrow(new SecurityException("fixture denied"));
            assertThat(service.delete(OWNER, PROJECT, "Thử AEB")).containsExactly(5L, 7L);
            files.verify(() -> org.springframework.util.FileSystemUtils.deleteRecursively(third));
        }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void lockedLocalFileCanBeCleanedAfterTheHandleIsClosed(@TempDir Path data) throws Exception {
        given(project("ACTIVE"));
        Path own = Files.createDirectories(data.resolve("runs/5"));
        Path file = Files.writeString(own.resolve("demo.txt"), "own");
        Path other = Files.createDirectories(data.resolve("runs/6"));
        Files.writeString(other.resolve("demo.txt"), "other");
        when(projects.runIds(PROJECT)).thenReturn(List.of(5L));
        when(runs.runDir(5L)).thenReturn(own);

        try (var handle = java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.WRITE,
                com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE)) {
            assertThat(service.delete(OWNER, PROJECT, "Thử AEB")).containsExactly(5L);
            assertThat(file).hasContent("own");
        }
        org.springframework.util.FileSystemUtils.deleteRecursively(own);
        assertThat(own).doesNotExist();
        assertThat(other.resolve("demo.txt")).hasContent("other");
    }

    @Test
    void projectDeletionLeavesExternalVideoObjectsForReconciliation(@TempDir Path data) throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var objects = new java.util.concurrent.ConcurrentHashMap<String, byte[]>();
        var methods = new java.util.concurrent.CopyOnWriteArrayList<String>();
        server.createContext("/", exchange -> {
            methods.add(exchange.getRequestMethod());
            if ("PUT".equals(exchange.getRequestMethod())) objects.put(exchange.getRequestURI().getPath(), exchange.getRequestBody().readAllBytes());
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        String oldId = System.getProperty("aws.accessKeyId"), oldSecret = System.getProperty("aws.secretAccessKey");
        System.setProperty("aws.accessKeyId", "fixture-access");
        System.setProperty("aws.secretAccessKey", "fixture-secret");
        try {
            var storage = new com.vsos.backend.service.simulation.CarlaVideoStorage("fixture", "us-east-1",
                    "http://127.0.0.1:" + server.getAddress().getPort(), true, "test-only");
            try {
                Path video = data.resolve("demo.mp4");
                Files.writeString(video, "demo");
                storage.upload(5L, video);
                storage.upload(6L, video);
                given(project("ACTIVE"));
                when(projects.runIds(PROJECT)).thenReturn(List.of(5L));
                when(runs.runDir(5L)).thenReturn(data.resolve("run-5"));
                doThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture failure"))
                        .doReturn(List.of(5L)).when(projects).delete(PROJECT, OWNER, "Thử AEB", "fixture-storage");

                assertThatThrownBy(() -> service.delete(OWNER, PROJECT, "Thử AEB"))
                        .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
                assertThat(objects).containsKeys("/fixture/test-only/runs/5/video.mp4", "/fixture/test-only/runs/6/video.mp4");
                service.delete(OWNER, PROJECT, "Thử AEB");

                assertThat(objects).containsKeys("/fixture/test-only/runs/5/video.mp4", "/fixture/test-only/runs/6/video.mp4");
                assertThat(methods).containsExactly("PUT", "PUT");
            } finally { storage.close(); }
        } finally {
            if (oldId == null) System.clearProperty("aws.accessKeyId"); else System.setProperty("aws.accessKeyId", oldId);
            if (oldSecret == null) System.clearProperty("aws.secretAccessKey"); else System.setProperty("aws.secretAccessKey", oldSecret);
            server.stop(0);
        }
    }

    // ------------------------------------------------------------------ hành trình

    private static Row summary(Object... overrides) {
        Map<String, Object> values = new HashMap<>(Map.of("baseline_id", BASELINE, "baseline_label", "v1.0", "rounds", 1L, "candidates", 0L,
                "families", 0L, "datasets", 0L, "optimizations", 0L, "optimizations_running", 0L, "regressions_running", 0L, "regressions_completed", 0L));
        values.put("last_activity_at", LocalDateTime.of(2026, 11, 1, 9, 0));
        for (int i = 0; i < overrides.length; i += 2) {
            values.put((String) overrides[i], overrides[i + 1]);
        }
        return new Row(values);
    }

    private static Row run(long variant, String status, boolean collision, Double minTtc, boolean falsePositive) {
        Map<String, Object> values = new HashMap<>();
        values.put("scenario_version_id", variant);
        values.put("status", status);
        values.put("collision_occurred", collision);
        values.put("min_ttc_s", minTtc);
        values.put("min_distance_m", null);
        values.put("is_false_positive", falsePositive);
        return new Row(values);
    }

    private static Map<JourneyStepKey, JourneyStatus> statuses(JourneyCounts counts) {
        Map<JourneyStepKey, JourneyStatus> out = new HashMap<>();
        for (JourneyStep step : ProjectService.steps(counts)) {
            out.put(step.key(), step.status());
        }
        return out;
    }

    private static JourneyCounts counts(int variants, int completed, int running, int failed, int datasets, int candidates,
                                        int optimizationsRunning, int regressionsRunning, int regressionsCompleted) {
        int familiesDone = variants > 0 && completed == variants ? 1 : 0;
        return new JourneyCounts(variants > 0 ? 1 : 0, variants, completed, running, failed, familiesDone, (variants > 0 ? 1 : 0) - familiesDone,
                completed, 0, 0, 0, datasets, candidates, 0, optimizationsRunning, regressionsRunning, regressionsCompleted, null, null);
    }

    @Test
    void anEmptyProjectStartsAtTheScenarioStep() {
        List<JourneyStep> steps = ProjectService.steps(counts(0, 0, 0, 0, 0, 0, 0, 0, 0));

        assertThat(steps).extracting(JourneyStep::status).containsOnly(TODO);
        assertThat(ProjectService.next(steps)).isEqualTo(JourneyStepKey.SCENARIO);
    }

    @Test
    void theBaselineIsDoneOnlyWhenEveryCurrentVariantHasACompletedRun() {
        assertThat(statuses(counts(4, 3, 0, 0, 0, 0, 0, 0, 0))).containsEntry(JourneyStepKey.BASELINE, TODO);
        assertThat(statuses(counts(4, 3, 1, 0, 0, 0, 0, 0, 0))).containsEntry(JourneyStepKey.BASELINE, RUNNING);
        assertThat(statuses(counts(4, 3, 0, 1, 0, 0, 0, 0, 0))).containsEntry(JourneyStepKey.BASELINE, FAILED);
        assertThat(statuses(counts(4, 4, 0, 0, 0, 0, 0, 0, 0))).containsEntry(JourneyStepKey.SCENARIO, DONE)
                .containsEntry(JourneyStepKey.BASELINE, DONE).containsEntry(JourneyStepKey.RESULTS, TODO);
    }

    @Test
    void addingAFamilyLaterKeepsTheBaselineStepDoneAndListsTheFamilyAsPending() {
        Map<Long, Long> twoFamilies = Map.of(1L, 1L, 2L, 1L, 3L, 2L);
        List<Row> firstFamilyDone = List.of(run(1, "COMPLETED", false, 4.0, false), run(2, "COMPLETED", false, 4.0, false));

        JourneyCounts counts = ProjectService.count(summary("families", 2L, "candidates", 1L), twoFamilies, firstFamilyDone);

        assertThat(counts.familiesBaselineDone()).isEqualTo(1);
        assertThat(counts.familiesBaselinePending()).isEqualTo(1);
        assertThat(statuses(counts)).containsEntry(JourneyStepKey.BASELINE, DONE).containsEntry(JourneyStepKey.IMPROVE, DONE);

        List<Row> secondFamilyRunning = List.of(firstFamilyDone.get(0), firstFamilyDone.get(1), run(3, "RUNNING", false, null, false));
        assertThat(statuses(ProjectService.count(summary("families", 2L), twoFamilies, secondFamilyRunning)))
                .containsEntry(JourneyStepKey.BASELINE, RUNNING);
    }

    @Test
    void resultsCountAsReadOnceTheUserMovesOnAndRunningWorkIsNeverDone() {
        assertThat(statuses(counts(4, 4, 0, 0, 1, 0, 0, 0, 0))).containsEntry(JourneyStepKey.RESULTS, DONE)
                .containsEntry(JourneyStepKey.IMPROVE, TODO);
        assertThat(statuses(counts(4, 4, 0, 0, 0, 2, 1, 0, 0))).containsEntry(JourneyStepKey.IMPROVE, RUNNING);
        assertThat(statuses(counts(4, 4, 0, 0, 0, 2, 0, 1, 0))).containsEntry(JourneyStepKey.IMPROVE, DONE)
                .containsEntry(JourneyStepKey.VERIFY, RUNNING);
    }

    @Test
    void aFinishedOptimizationRunCountsAsImprovementWithoutCountingItsTrialsAsCandidates() {
        JourneyCounts counts = ProjectService.count(summary("families", 1L, "optimizations", 1L), Map.of(1L, 1L),
                List.of(run(1, "COMPLETED", false, 4.0, false)));

        assertThat(counts.candidates()).isZero();
        assertThat(counts.optimizations()).isEqualTo(1);
        assertThat(statuses(counts)).containsEntry(JourneyStepKey.RESULTS, DONE).containsEntry(JourneyStepKey.IMPROVE, DONE)
                .containsEntry(JourneyStepKey.VERIFY, TODO);
    }

    @Test
    void aFinishedRoundHasNoNextStep() {
        List<JourneyStep> steps = ProjectService.steps(counts(4, 4, 0, 0, 0, 1, 0, 0, 1));

        assertThat(steps).extracting(JourneyStep::status).containsOnly(DONE);
        assertThat(ProjectService.next(steps)).isNull();
    }

    @Test
    void baselineOutcomesUseTheSharedClassificationAndIgnoreOldVariants() {
        List<Row> runs = List.of(
                run(1, "COMPLETED", true, 0.2, false),
                run(2, "COMPLETED", false, 0.6, false),
                run(3, "COMPLETED", false, 3.0, true),
                run(4, "RUNNING", false, null, false),
                run(5, "FAILED", false, null, false),
                run(99, "COMPLETED", true, 0.1, false));

        JourneyCounts counts = ProjectService.count(summary("families", 1L), Map.of(1L, 1L, 2L, 1L, 3L, 1L, 4L, 1L, 5L, 1L), runs);

        assertThat(counts.variants()).isEqualTo(5);
        assertThat(counts.baselineCompleted()).isEqualTo(3);
        assertThat(counts.baselineRunning()).isEqualTo(1);
        assertThat(counts.baselineFailed()).isEqualTo(1);
        assertThat(counts.collisions()).isEqualTo(1);
        assertThat(counts.nearMisses()).isEqualTo(1);
        assertThat(counts.safe()).isEqualTo(1);
        assertThat(counts.falseActivations()).isEqualTo(1);
    }

    @Test
    void onlyTheOwnerReadsTheJourneyCountedOnTheConfiguredSimulator() {
        when(projects.row(PROJECT)).thenReturn(project("ACTIVE"));
        when(projects.journeySummary(PROJECT)).thenReturn(summary("families", 1L));
        when(projects.currentVariantFamilies(PROJECT)).thenReturn(Map.of(1L, 1L));
        when(projects.latestBaselineRuns(PROJECT, BASELINE, SIMULATOR)).thenReturn(List.of(run(1, "COMPLETED", false, 4.0, false)));

        ProjectJourney journey = service.journey(OWNER, PROJECT);

        assertThat(journey.round()).isEqualTo(1);
        assertThat(journey.baselineLabel()).isEqualTo("v1.0");
        assertThat(journey.next()).isEqualTo(JourneyStepKey.RESULTS);
        assertError(() -> service.journey(OWNER + 1, PROJECT), ProjectError.PROJECT_NOT_YOURS, "Project #21 không phải project cá nhân của bạn.");
    }

    // ------------------------------------------------------------------ dùng ứng viên làm baseline

    private static RegressionTestRow test(String executionStatus, String verdict) {
        return new RegressionTestRow(TEST, PROJECT, 3L, BASELINE, CANDIDATE, VEHICLE, "kinematic", "Kiểm chứng v2", Map.of(), executionStatus,
                verdict, 6L, 0L, OWNER, LocalDateTime.of(2026, 11, 1, 9, 0), null);
    }

    private void givenAdoptable(String executionStatus, String verdict, String baselineStatus, String candidateStatus) {
        given(project("ACTIVE"));
        when(regressions.lockTest(PROJECT, TEST)).thenReturn(test(executionStatus, verdict));
        when(regressions.lockVersionStatuses(BASELINE, CANDIDATE)).thenReturn(Map.of(BASELINE, baselineStatus, CANDIDATE, candidateStatus));
        when(regressions.versionsById(BASELINE, CANDIDATE)).thenReturn(Map.of(
                BASELINE, new Row(Map.of("label", "v1.0", "version_no", 1)), CANDIDATE, new Row(Map.of("label", "v2", "version_no", 2))));
        when(regressions.candidateRuns(TEST)).thenReturn(List.of(new com.vsos.backend.dto.regression.RegressionRecords.CandidateRun(102, 10, 101)));
        when(regressions.runResults(any())).thenReturn(Map.of(
                101L, new com.vsos.backend.dto.regression.RegressionRecords.RunResult(101, "COMPLETED", false, 3.0, 4.0, null, false, "PASS", null, null, true),
                102L, new com.vsos.backend.dto.regression.RegressionRecords.RunResult(102, "COMPLETED", false, 3.0, 4.0, null, false, "PASS", null, null, true)));
    }

    @Test
    void personalBaselineAdoptionRechecksEvidenceInsteadOfTrustingHistoricalPassedLabel() {
        givenAdoptable("COMPLETED", "PASSED", "BASELINE", "CANDIDATE");
        when(regressions.runResults(any())).thenReturn(Map.of());
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.TEST_EVIDENCE_INCOMPLETE,
                "Bằng chứng kiểm chứng thiếu hoặc không hợp lệ. Hãy chạy lại kiểm chứng trước khi đổi baseline.");
        verify(regressions, never()).archiveVersion(anyLong());
        verify(regressions, never()).promoteToBaseline(anyLong());
    }

    private static AdoptRequest adopt() {
        return new AdoptRequest("  Sửa 6 ca, không ca nào xấu đi  ", true);
    }

    @Test
    void aPassedCandidateBecomesTheBaselineWithTheReasonKept() {
        givenAdoptable("COMPLETED", "PASSED", "BASELINE", "CANDIDATE");

        service.adopt(OWNER, PROJECT, TEST, adopt());

        var order = inOrder(regressions, projects);
        order.verify(regressions).archiveVersion(BASELINE);
        order.verify(regressions).promoteToBaseline(CANDIDATE);
        order.verify(projects).appendVersionNote(CANDIDATE, "Dùng làm baseline thay v1.0 sau kiểm chứng RT-031: Sửa 6 ca, không ca nào xấu đi");
        verify(regressions, never()).insertRecommendation(anyLong(), anyLong(), anyLong(), anyString(), any(), anyLong());
    }

    @Test
    void adoptingNeedsAReasonAConfirmationAndAFinishedPassedTest() {
        givenAdoptable("RUNNING", null, "BASELINE", "CANDIDATE");

        assertError(() -> service.adopt(OWNER, PROJECT, TEST, new AdoptRequest(" ", true)), ProjectError.REASON_REQUIRED,
                "Ghi lý do chọn ứng viên này làm baseline.");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, new AdoptRequest("a".repeat(70_000), true)), ProjectError.REASON_TOO_LONG,
                "Lý do tối đa 2000 ký tự (đang có 70000).");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, new AdoptRequest("🚗".repeat(2001), true)), ProjectError.REASON_TOO_LONG,
                "Lý do tối đa 2000 ký tự (đang có 2001).");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, new AdoptRequest("Đạt", null)), ProjectError.CONFIRM_REQUIRED,
                "Xác nhận bạn đã xem kết quả kiểm chứng trước khi đổi baseline.");
        assertError(() -> service.adopt(OWNER, PROJECT, 404L, adopt()), ProjectError.TEST_NOT_FOUND,
                "Không tìm thấy lần kiểm chứng #404 trong project này.");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.TEST_NOT_FINISHED, "Lần kiểm chứng #31 chưa chạy xong.");

        givenAdoptable("COMPLETED", "REGRESSED", "BASELINE", "CANDIDATE");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.TEST_NOT_PASSED,
                "Ứng viên v2 chưa đạt tiêu chí kiểm chứng nên không dùng làm baseline được.");
        verify(regressions, never()).promoteToBaseline(anyLong());
    }

    @Test
    void anOutdatedTestOrADecidedCandidateCannotChangeTheBaseline() {
        givenAdoptable("COMPLETED", "PASSED", "ARCHIVED", "CANDIDATE");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.BASELINE_CHANGED,
                "Baseline v1.0 đã được thay sau lần kiểm chứng này. Hãy kiểm chứng lại với baseline hiện hành.");

        givenAdoptable("COMPLETED", "PASSED", "BASELINE", "BASELINE");
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.CANDIDATE_ALREADY_DECIDED,
                "Ứng viên v2 đã được xử lý trước đó.");

        given(project("ARCHIVED"));
        assertError(() -> service.adopt(OWNER, PROJECT, TEST, adopt()), ProjectError.PROJECT_ARCHIVED,
                "Project “Thử AEB” đang lưu trữ. Bỏ lưu trữ để mở lại.");
        verify(regressions, never()).archiveVersion(anyLong());
    }

    // ------------------------------------------------------------------ sửa project và các nhánh còn lại

    @Test
    void anUpdateKeepsEveryFieldThatIsNotSent() {
        given(project("ACTIVE", "description", "Mô tả cũ", "run_count", 3));

        service.update(OWNER, PROJECT, new ProjectRequest(null, null, null));

        verify(projects).update(eq(PROJECT), eq("Thử AEB"), eq("Mô tả cũ"), eq(VEHICLE), any());
        verify(projects, never()).existingName(anyLong(), anyString(), anyLong());
        verify(projects, never()).supportedVehicle(any());
    }

    @Test
    void renamingIgnoresTheProjectItselfAndABlankDescriptionClearsIt() {
        given(project("ACTIVE", "description", "Mô tả cũ"));

        service.update(OWNER, PROJECT, new ProjectRequest("  Thử AEB  ", "   ", null));

        verify(projects).existingName(OWNER, "Thử AEB", PROJECT);
        verify(projects).update(eq(PROJECT), eq("Thử AEB"), isNull(), eq(VEHICLE), any());
    }

    @Test
    void someoneElsesProjectCannotBeEdited() {
        given(project("ACTIVE", "created_by_user_id", 8L));

        assertError(() -> service.update(OWNER, PROJECT, new ProjectRequest("Lấy", null, null)), ProjectError.PROJECT_NOT_YOURS,
                "Project #21 không phải project cá nhân của bạn.");
        assertError(() -> service.archive(OWNER, PROJECT), ProjectError.PROJECT_NOT_YOURS, "Project #21 không phải project cá nhân của bạn.");
        assertError(() -> service.delete(OWNER, PROJECT, "Thử AEB"), ProjectError.PROJECT_NOT_YOURS,
                "Project #21 không phải project cá nhân của bạn.");
        verify(projects, never()).update(anyLong(), any(), any(), any(), any());
        verify(projects, never()).setStatus(anyLong(), anyString(), any());
        verify(projects, never()).delete(anyLong(), anyLong(), anyString(), anyString());
    }

    @Test
    void nameAndDescriptionLengthsCountCharactersNotUtf16Units() {
        when(projects.insert(anyString(), any(), anyLong(), anyLong(), any())).thenReturn(PROJECT);
        given(project("ACTIVE"));
        String car = "🚗";

        service.create(OWNER, new ProjectRequest(car.repeat(ProjectService.NAME_MAX), car.repeat(ProjectService.DESCRIPTION_MAX), null));

        verify(projects).insert(eq(car.repeat(ProjectService.NAME_MAX)), eq(car.repeat(ProjectService.DESCRIPTION_MAX)), eq(OWNER), eq(VEHICLE), any());
        assertError(() -> service.create(OWNER, new ProjectRequest(car.repeat(ProjectService.NAME_MAX + 1), null, null)),
                ProjectError.NAME_TOO_LONG, "Tên project tối đa 150 ký tự (đang có 151).");
    }

    @Test
    void vehicleOptionsComeFromTheSupportedCatalog() {
        Map<String, Object> audi = new HashMap<>(Map.of("id", 1L, "name", "Audi e-tron", "is_default", 1L,
                "length_m", new BigDecimal("4.90"), "mass_kg", new BigDecimal("2490.0"), "max_brake_decel_mps2", 9.0));
        audi.put("width_m", null);
        Map<String, Object> tesla = new HashMap<>(Map.of("id", 2L, "name", "Tesla Model 3", "is_default", 0L));
        when(projects.supportedVehicles()).thenReturn(List.of(new Row(audi), new Row(tesla)));

        assertThat(service.vehicles()).containsExactly(
                new VehicleOption(1L, "Audi e-tron", true, 4.9, null, 2490.0, 9.0),
                new VehicleOption(2L, "Tesla Model 3", false, null, null, null, null));
    }

    @Test
    void aProjectWithoutABaselineStillShowsRoundOneAtTheScenarioStep() {
        when(projects.row(PROJECT)).thenReturn(project("ACTIVE"));
        when(projects.journeySummary(PROJECT)).thenReturn(summary("baseline_id", null, "baseline_label", null, "rounds", 0L));

        ProjectJourney journey = service.journey(OWNER, PROJECT);

        assertThat(journey.round()).isEqualTo(1);
        assertThat(journey.baselineLabel()).isNull();
        assertThat(journey.next()).isEqualTo(JourneyStepKey.SCENARIO);
        verify(projects, never()).latestBaselineRuns(anyLong(), anyLong(), anyString());
    }

    @Test
    void pausedRunsCountAsRunningAndStoppedRunsAsFailed() {
        JourneyCounts counts = ProjectService.count(summary("families", 1L), Map.of(1L, 1L, 2L, 1L, 3L, 1L),
                List.of(run(1, "PAUSED", false, null, false), run(2, "STOPPED", false, null, false), run(3, "PENDING", false, null, false)));

        assertThat(counts.baselineRunning()).isEqualTo(2);
        assertThat(counts.baselineFailed()).isEqualTo(1);
        assertThat(counts.baselineCompleted()).isZero();
        assertThat(counts.familiesBaselinePending()).isEqualTo(1);
        assertThat(statuses(counts)).containsEntry(JourneyStepKey.BASELINE, RUNNING);
    }
}
