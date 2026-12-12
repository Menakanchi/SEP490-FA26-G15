package com.vsos.backend.service.simulation;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.*;
import com.vsos.backend.common.Json;
import com.vsos.backend.common.Vs;
import com.vsos.backend.config.VehicSimProperties;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Queries;
import com.vsos.backend.repository.common.Row;
import com.vsos.backend.service.scenario.FamilyService;

class CarlaWebTest {
    private Db db;
    private VehicSimProperties props;
    private RunService runs;
    private TransactionTemplate tx;
    private TaskExecutor executor;
    @TempDir Path directory;

    @BeforeEach
    void setUp() {
        db = mock(Db.class);
        props = mock(VehicSimProperties.class);
        when(props.simulator()).thenReturn("carla-xosc");
        when(props.carlaVersion()).thenReturn("0.9.16");
        when(props.carlaCommand()).thenReturn("[\"python\",\"worker/run_xosc.py\"]");
        when(props.dataRoot()).thenReturn(directory.toString());
        when(props.maxActiveRunsPerUser()).thenReturn(1);
        when(db.scalar(anyString(), any(Object[].class))).thenReturn(0L);
        when(db.insert(anyString(), any(Object[].class))).thenReturn(70L);
        when(db.first(anyString(), any(Object[].class))).thenReturn(new Row(Json.obj("id", 42L, "scenario_id", 3L,
                "scenario_version_id", 4L, "carla_vehicle_model_id", 5L, "aeb_version_id", 6L,
                "random_seed", 123456L, "run_config_json", Json.write(Map.of("ego_speed_kmh", 40)))));
        when(db.first(startsWith("SELECT p.status"), any(Object[].class))).thenReturn(
                new Row(Json.obj("status", "ACTIVE", "workspace_id", 3L, "workspace_status", "ACTIVE", "user_role", "ENGINEER", "member_id", 7L)));
        tx = mock(TransactionTemplate.class);
        executor = mock(TaskExecutor.class);
        runs = new RunService(db, mock(Queries.class), props, executor, mock(ApplicationEventPublisher.class),
                tx, mock(FamilyService.class), mock(com.vsos.backend.service.analysis.FailureAnalysisService.class)).useCommandProbe(executable -> true);
    }

    @Test
    void xoscProfileHasADifferentIdentityFromDirectCarla() {
        assertThat(runs.configuredSimulator()).isEqualTo("carla-0.9.16-xosc17");
        when(props.simulator()).thenReturn("carla");
        assertThat(runs.configuredSimulator()).isEqualTo("carla-0.9.16");
    }

    @Test
    void carlaReplayKeepsOriginalVariantVehicleAebAndSeedWithoutCrossSimulatorBaselineLink() {
        assertThat(runs.runOnCarla(1, 42, 7)).isEqualTo(70);
        var call = mockingDetails(db).getInvocations().stream().filter(i -> i.getMethod().getName().equals("insert")).findFirst().orElseThrow();
        assertThat(java.util.Arrays.asList(call.getArguments()).subList(1, 8)).containsExactly(1L, 3L, 4L, 5L, 6L, "CARLA", "carla-0.9.16-xosc17");
        assertThat(call.getArguments()[8]).isEqualTo(0.01); // CARLA chạy ở 100 Hz, ghi đúng vào fixed_delta_seconds
        assertThat(call.getArguments()[11]).isNull(); // baseline_run_id chỉ dành cho cặp cùng simulator
        assertThat(call.getArguments()[12]).isNull(); // optimization_trial_id: replay không thuộc trial tối ưu nào
        assertThat(call.getArguments()[14]).isEqualTo(123456L);
        verify(db).first("SELECT * FROM simulation_runs WHERE id = ? AND project_id = ?", 42L, 1L);
    }

    @Test
    void replayCannotBypassTheActiveRunQuota() {
        when(db.scalar(anyString(), any(Object[].class))).thenReturn(1L);
        assertThatThrownBy(() -> runs.runOnCarla(1, 42, 7)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(429));
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void calibratedBrakeTorqueGoesIntoTheBundleOnlyWhenTheVehicleHasOne() {
        // ADR-051: max_brake_torque_nm của xe tới CARLA qua physics.wheels; xe chưa hiệu chuẩn giữ bundle cũ (không có wheels).
        Map<String, Object> calibrated = Json.obj("carla_blueprint_id", "vehicle.audi.etron", "mass_kg", 2100.0, "height_m", 1.67,
                "max_brake_torque_nm", 2400.0, "carla_full_brake_decel_mps2", 9.5);
        Map<String, Object> carla = RunService.carlaVehicle(new Row(calibrated));
        assertThat((Map<String, Object>) carla.get("physics")).containsEntry("wheels", Map.of("max_brake_torque", 2400.0));
        assertThat(carla).containsEntry("full_brake_decel_mps2", 9.5);

        Map<String, Object> stock = Json.obj("carla_blueprint_id", "vehicle.audi.etron", "mass_kg", 2100.0, "height_m", 1.67);
        assertThat((Map<String, Object>) RunService.carlaVehicle(new Row(stock)).get("physics")).doesNotContainKey("wheels");
    }

    @Test
    void stepFollowsTheSimulatorIdentity() {
        assertThat(RunService.stepFor("carla-0.9.16-xosc17")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc16")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc15")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc14")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc13")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc12")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc11")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc10")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc9")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc8")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc7")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc6")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc5")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc4")).isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc3")).as("run xosc3 cũ giữ bước của nó").isEqualTo(0.01);
        assertThat(RunService.stepFor("carla-0.9.16-xosc2")).isEqualTo(0.05);
        assertThat(RunService.stepFor("carla-0.9.16")).isEqualTo(0.05);
        assertThat(RunService.stepFor(RunService.KINEMATIC_SIMULATOR)).isEqualTo(0.05);
    }

    @Test
    void oldDirectRunnerConfigurationCannotQueueAnXoscJob() {
        when(props.simulator()).thenReturn("carla");
        assertThatThrownBy(() -> runs.runOnCarla(1, 42, 7)).isInstanceOf(Vs.InvalidRequestException.class)
                .hasMessageContaining("OpenSCENARIO");
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    void queuedOldXoscRunFailsBeforeBuildingBundleOrLaunchingWorker() {
        for (String old : List.of("xosc1", "xosc2", "xosc3", "xosc4", "xosc5", "xosc15")) {
            reset(db);
            queuedRunWithProfileFailsBeforeLaunchingWorker("carla-0.9.16-" + old, old);
        }
    }

    /** Bộ động học 1.0 (impact_speed_mps = tốc độ ego) đã đổi sang 1.1 (vận tốc tương đối, 13/11/2026): run 1.0 còn chờ báo rõ, không chạy bằng định nghĩa mới. */
    @Test
    void queuedLegacyKinematicRunFailsInsteadOfRunningUnderTheNewDefinition() {
        queuedRunWithProfileFailsBeforeLaunchingWorker(com.vsos.core.bridge.Bundle.LEGACY_KINEMATIC_SIMULATOR, "vehicsim-kinematic-1.0");
    }

    /** ADR-042 gỡ runner JSON trực tiếp (run_variant.py): run cũ của profile đó báo rõ thay vì đưa bundle JSON cho run_xosc.py. */
    @Test
    void queuedDirectRunnerRunFailsBeforeLaunchingWorker() {
        queuedRunWithProfileFailsBeforeLaunchingWorker("carla-0.9.16", "runner JSON trực tiếp");
    }

    @Test
    void removedDirectRunnerModeCannotCreateNewRuns() {
        when(props.simulator()).thenReturn("carla");
        assertThatThrownBy(runs::simulatorForNewRuns).isInstanceOf(Vs.InvalidRequestException.class).hasMessageContaining("carla-xosc");
        when(props.simulator()).thenReturn("carla-xosc");
        assertThat(runs.simulatorForNewRuns()).isEqualTo("carla-0.9.16-xosc17");
    }

    @Test
    void carlaRunsAreRefusedWhenTheRunnerCommandDoesNotStart() {
        // Windows: "python3" là file giả trong WindowsApps — có trên PATH nhưng thoát mã 9009; trước đây mọi run xếp hàng rồi FAILED.
        java.util.List<String> probed = new java.util.ArrayList<>();
        runs.useCommandProbe(executable -> { probed.add(executable); return false; });

        assertThatThrownBy(runs::simulatorForNewRuns).isInstanceOf(Vs.InvalidRequestException.class)
                .hasMessageContaining("\"python\"").hasMessageContaining("VEHICSIM_SIMULATOR=kinematic");
        // Lần lỗi không được nhớ: cài Python xong là chạy được, không cần khởi động lại backend.
        assertThatThrownBy(runs::simulatorForNewRuns).isInstanceOf(Vs.InvalidRequestException.class);
        assertThat(probed).containsExactly("python", "python");
    }

    @Test
    void aWorkingRunnerCommandIsProbedOnlyOnce() {
        java.util.List<String> probed = new java.util.ArrayList<>();
        runs.useCommandProbe(executable -> { probed.add(executable); return true; });

        assertThat(runs.simulatorForNewRuns()).isEqualTo("carla-0.9.16-xosc17");
        assertThat(runs.simulatorForNewRuns()).isEqualTo("carla-0.9.16-xosc17");
        assertThat(probed).containsExactly("python");
    }

    @Test
    void kinematicRunsNeverProbeTheCarlaCommand() {
        when(props.simulator()).thenReturn("kinematic");
        runs.useCommandProbe(executable -> { throw new AssertionError("không được thử lệnh CARLA khi chạy bộ động học"); });

        assertThat(runs.simulatorForNewRuns()).isEqualTo(RunService.KINEMATIC_SIMULATOR);
    }

    private void queuedRunWithProfileFailsBeforeLaunchingWorker(String profile, String expectedReason) {
        when(tx.execute(any())).thenReturn(true);
        doAnswer(call -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback = call.getArgument(0);
            callback.accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        when(db.first("SELECT * FROM simulation_runs WHERE id = ?", 42L))
                .thenReturn(new Row(Json.obj("id", 42L, "simulator_version", profile)));

        runs.executeRun(42L);

        verify(db).update(eq("UPDATE simulation_runs SET status = 'FAILED', error_message = ?, ended_at = ? WHERE id = ?"),
                contains(expectedReason), any(), eq(42L));
        verify(props, never()).carlaCommand();
        verify(db, never()).scalar(anyString(), any(Object[].class));
    }

    @Test
    void artifactNamesCannotEscapeTheRunDirectory() throws Exception {
        for (String name : List.of("../bundle.json", "..\\result.json", "result.json", "/etc/passwd")) {
            assertThatThrownBy(() -> runs.carlaFile(1, 42, name)).isInstanceOf(Vs.NotFoundException.class);
        }
        Path image = directory.resolve("runs/42/sensors/camera/00000001.png");
        Files.createDirectories(image.getParent());
        Files.write(image, new byte[]{1, 2, 3});
        assertThat(runs.carlaFile(1, 42, "00000001.png")).isEqualTo(image);
        Path groundTruth = directory.resolve("runs/42/sensors/ground_truth.csv");
        Files.writeString(groundTruth, "frame,sim_time_s\n");
        assertThat(runs.carlaFile(1, 42, "ground_truth.csv")).isEqualTo(groundTruth);
        when(db.first(anyString(), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> runs.carlaFile(2, 42, "00000001.png")).isInstanceOf(Vs.NotFoundException.class);
    }

    @Test
    void cameraFramesPastEightDigitsAreListedInFrameOrderAndServed() throws Exception {
        // Server CARLA chạy liên tục vài ngày: số frame vượt 99 999 999 (run 243 ngày 03/12/2026 ghi 104029731.png).
        Path sensors = directory.resolve("runs/42/sensors");
        Files.createDirectories(sensors.resolve("camera"));
        Files.writeString(sensors.resolve("frames.csv"), "t,speed\n");
        Files.writeString(sensors.resolve("collisions.json"), "[]");
        for (String name : List.of("100000002.png", "99999998.png", "104029731.png", "100000000.png", "1.png", "notes.txt")) {
            Files.write(sensors.resolve("camera").resolve(name), new byte[]{1});
        }
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class)).get("camera_frames"))
                .isEqualTo(List.of("99999998.png", "100000000.png", "100000002.png", "104029731.png"));
        assertThat(runs.carlaFile(1, 42, "104029731.png")).isEqualTo(sensors.resolve("camera/104029731.png"));
        for (String name : List.of("1.png", "../104029731.png", "12345678901234567890.png")) {
            assertThatThrownBy(() -> runs.carlaFile(1, 42, name)).isInstanceOf(Vs.NotFoundException.class);
        }
    }

    @Test
    void theReplayVideoIsServedOnlyForAnExistingRunOfTheProject() throws Exception {
        assertThatThrownBy(() -> runs.carlaVideo(1, 42)).as("chưa có video").isInstanceOf(Vs.NotFoundException.class);
        Path video = directory.resolve("runs/42/" + RunService.VIDEO_FILE);
        Files.createDirectories(video.getParent());
        Files.write(video, new byte[]{0, 0, 0, 24});
        assertThat(runs.carlaVideo(1, 42)).isEqualTo(video);
        when(db.first(anyString(), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> runs.carlaVideo(2, 42)).as("run của project khác").isInstanceOf(Vs.NotFoundException.class);
    }

    @Test
    void videoLinkRequiresProjectAndOnlySignsTheExpectedRunObject() throws Exception {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        runs.setVideoStorage(storage);
        when(db.first(startsWith("SELECT storage_url FROM simulation_artifacts"), any(Object[].class)))
                .thenReturn(new Row(Json.obj("storage_url", "s3://private/runs/42/video.mp4")));
        when(storage.matches(42, "s3://private/runs/42/video.mp4")).thenReturn(true);
        when(storage.viewingUrl(42, false)).thenReturn("https://storage.example/signed");
        assertThat(runs.carlaVideoUrl(1, 42, false)).isEqualTo("https://storage.example/signed");
        when(db.first(startsWith("SELECT id FROM simulation_runs WHERE id"), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> runs.carlaVideoUrl(2, 42, false)).isInstanceOf(Vs.NotFoundException.class);
        verify(storage, times(1)).viewingUrl(42, false);
    }

    @Test
    void localVideoLinkFallsBackWithoutSigningUnknownObject() throws Exception {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        runs.setVideoStorage(storage);
        when(db.first(startsWith("SELECT storage_url FROM simulation_artifacts"), any(Object[].class)))
                .thenReturn(new Row(Json.obj("storage_url", "s3://another-bucket/runs/42/video.mp4")));
        Path video = directory.resolve("runs/42/video.mp4");
        Files.createDirectories(video.getParent());
        Files.write(video, new byte[]{1});
        assertThat(runs.carlaVideoUrl(1, 42, false)).isNull();
        verify(storage, never()).viewingUrl(anyLong(), anyBoolean());
    }

    @Test
    void failedUploadPreservesTheLocalVideoAndResultLocation() throws Exception {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        runs.setVideoStorage(storage);
        when(storage.enabled()).thenReturn(true);
        Path video = directory.resolve("video.mp4");
        Files.write(video, new byte[]{1, 2});
        when(storage.upload(42, video)).thenThrow(new IllegalStateException("storage unavailable"));
        assertThat(runs.storeVideo(42, video)).isEqualTo(video.toString());
        assertThat(Files.readAllBytes(video)).containsExactly(1, 2);
    }

    @Test
    void sensorDataStillShowsCloudVideoAfterLocalVideoIsRemoved() throws Exception {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        runs.setVideoStorage(storage);
        when(storage.enabled()).thenReturn(true);
        String location = "s3://private/runs/42/video.mp4";
        when(storage.matches(42, location)).thenReturn(true);
        when(storage.viewingUrl(42, false)).thenReturn("https://storage.example/signed");
        when(db.first(startsWith("SELECT storage_url FROM simulation_artifacts"), any(Object[].class)))
                .thenReturn(new Row(Json.obj("storage_url", location)));
        Path sensors = directory.resolve("runs/42/sensors");
        Files.createDirectories(sensors);
        Files.writeString(sensors.resolve("frames.csv"), "t,speed\n");
        Files.writeString(sensors.resolve("collisions.json"), "[]");
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class))).containsEntry("has_video", true);
        assertThat(runs.carlaVideoUrl(1, 42, false)).isEqualTo("https://storage.example/signed");
    }

    @Test
    void cameraRunsLeaveVideoEncodingToTheBackendOnceTheCarlaLockIsFree() {
        Path input = directory.resolve("runs/42/scenario.xosc");
        Path folder = directory.resolve("runs/42");
        assertThat(runs.workerCommand(input, folder, true)).as("không có CarlaVideoService: worker tự ghép như trước")
                .containsExactly("python", "worker/run_xosc.py", input.toString(), "--out", folder.toString(), "--fast");
        runs.setVideos(mock(CarlaVideoService.class));
        assertThat(runs.workerCommand(input, folder, true)).as("không ghi camera thì không có gì để ghép").doesNotContain("--defer-video");
        when(props.carlaCommand()).thenReturn("[\"python\",\"worker/run_xosc.py\",\"--camera\",\"--hud\"]");
        assertThat(runs.workerCommand(input, folder, true)).endsWith("--fast", "--defer-video");
    }

    @Test
    void onlyOptimizationRunsSkipTheCameraToRunFaster() {
        Path input = directory.resolve("runs/42/scenario.xosc");
        Path folder = directory.resolve("runs/42");
        runs.setVideos(mock(CarlaVideoService.class));
        when(props.carlaCommand()).thenReturn("[\"python\",\"worker/run_xosc.py\",\"--camera\",\"--hud\"]");
        assertThat(RunService.recordsCamera("BASELINE")).isTrue();
        assertThat(RunService.recordsCamera("EVALUATION")).isTrue();
        assertThat(RunService.recordsCamera("ROBUSTNESS")).isTrue();
        // Reviewer xem lại video lượt regression trước khi Accept / Reject (ADR-085, cập nhật 12/12/2026).
        assertThat(RunService.recordsCamera("REGRESSION")).isTrue();
        assertThat(RunService.recordsCamera("OPTIMIZATION")).isFalse();
        assertThat(runs.workerCommand(input, folder, false))
                .containsExactly("python", "worker/run_xosc.py", "--hud", input.toString(), "--out", folder.toString(), "--fast");
    }

    @Test
    void sensorDataExplainsThatTrialRunsHaveNoCamera() throws Exception {
        Path sensors = directory.resolve("runs/42/sensors");
        Files.createDirectories(sensors);
        Files.writeString(sensors.resolve("frames.csv"), "t,speed\n");
        Files.writeString(sensors.resolve("collisions.json"), "[]");
        when(db.scalar(startsWith("SELECT purpose FROM simulation_runs"), any(Object[].class))).thenReturn("OPTIMIZATION");
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class))).containsEntry("camera_skipped", true);
        when(db.scalar(startsWith("SELECT purpose FROM simulation_runs"), any(Object[].class))).thenReturn("BASELINE");
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class))).containsEntry("camera_skipped", false);
        when(db.scalar(startsWith("SELECT purpose FROM simulation_runs"), any(Object[].class))).thenReturn("REGRESSION");
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class))).containsEntry("camera_skipped", false);
    }

    @Test
    void videoToolUsesTheWorkerPythonAndTheScriptNextToRunXosc() {
        when(props.carlaCommand()).thenReturn("[\"D:/venv/python.exe\",\"D:/repo/worker/run_xosc.py\",\"--camera\"]");
        assertThat(runs.videoTool()).containsExactly("D:/venv/python.exe", Path.of("D:/repo/worker/make_video.py").toString());
        when(props.carlaCommand()).thenReturn("[\"python\",\"worker/run_xosc.py\"]");
        assertThat(runs.videoTool()).containsExactly("python", runs.repoRoot().resolve("worker/make_video.py").toString());
        when(props.carlaCommand()).thenReturn("");
        assertThat(runs.videoTool()).isEmpty();
    }

    @Test
    void sensorDataSaysTheVideoIsStillBeingEncoded() throws Exception {
        CarlaVideoService videos = mock(CarlaVideoService.class);
        runs.setVideos(videos);
        when(videos.pending(42)).thenReturn(true);
        Path sensors = directory.resolve("runs/42/sensors");
        Files.createDirectories(sensors.resolve("camera"));
        Files.writeString(sensors.resolve("frames.csv"), "t,speed\n");
        Files.writeString(sensors.resolve("collisions.json"), "[]");
        Files.write(sensors.resolve("camera/104029731.png"), new byte[]{1});
        var data = runs.carlaData(1, 42, mock(TelemetryMetricsService.class));
        assertThat(data).containsEntry("video_pending", true).containsEntry("has_video", false);
        assertThat(data.get("camera_frames")).isEqualTo(List.of("104029731.png"));  // vẫn xem từng ảnh trong lúc chờ
        when(videos.pending(42)).thenReturn(false);
        assertThat(runs.carlaData(1, 42, mock(TelemetryMetricsService.class))).containsEntry("video_pending", false);
    }

    @Test
    void startupQueuesVideosLeftUnencodedButNotThoseAlreadyEncodedLocally() throws Exception {
        CarlaVideoService videos = mock(CarlaVideoService.class);
        runs.setVideos(videos);
        when(videos.schedule(anyLong(), anyLong(), any(Path.class), any())).thenReturn(true);
        when(db.list(startsWith("SELECT r.id, r.attempt FROM simulation_runs r"), any(Object[].class)))
                .thenReturn(List.of(new Row(Json.obj("id", 42L, "attempt", 2L)), new Row(Json.obj("id", 43L, "attempt", 1L))));
        Files.createDirectories(directory.resolve("runs/43"));
        Files.write(directory.resolve("runs/43/" + RunService.VIDEO_FILE), new byte[]{1});
        assertThat(runs.recoverVideos()).isEqualTo(1);
        verify(videos).schedule(42L, 2L, directory.resolve("runs/42"), runs.videoTool());
        verify(videos, never()).schedule(eq(43L), anyLong(), any(Path.class), any());
    }

    private void stubCancelLookup(String status, Object regressionTestId) {
        var row = new java.util.HashMap<String, Object>(Json.obj("id", 42L, "status", status));
        row.put("regression_test_id", regressionTestId);
        row.put("optimization_trial_id", null);
        when(db.first(eq("SELECT id, status, regression_test_id, optimization_trial_id FROM simulation_runs WHERE id = ? AND project_id = ?"),
                any(Object[].class))).thenReturn(new Row(row));
        doAnswer(call -> ((org.springframework.transaction.support.TransactionCallback<?>) call.getArgument(0)).doInTransaction(null))
                .when(tx).execute(any());
        doAnswer(call -> {
            java.util.function.Consumer<org.springframework.transaction.TransactionStatus> callback = call.getArgument(0);
            callback.accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
    }

    @Test
    void pendingRunIsStoppedImmediatelyAndNeverClaimedByTheWorker() {
        stubCancelLookup("PENDING", null);
        when(db.update(anyString(), any(Object[].class))).thenReturn(1);

        assertThat(runs.cancelRun(1, 42, 7)).isEqualTo("STOPPED");

        verify(db).update(eq("UPDATE simulation_runs SET status = 'STOPPED', error_message = ?, ended_at = ? WHERE id = ? AND status = 'PENDING'"),
                any(), any(), eq(42L));
    }

    @Test
    void archivedWorkspaceCannotCancelRun() {
        stubCancelLookup("PENDING", null);
        when(db.first(startsWith("SELECT p.status"), any(Object[].class))).thenReturn(
                new Row(Json.obj("status", "ACTIVE", "workspace_id", 3L, "workspace_status", "ARCHIVED", "user_role", "ENGINEER", "member_id", 7L)));
        assertThatThrownBy(() -> runs.cancelRun(1, 42, 7)).isInstanceOf(ResponseStatusException.class);
        verify(db, never()).update(anyString(), any(Object[].class));
    }

    /** Tiến trình giả làm worker mồ côi: sống lâu, không đọc file cờ nên chỉ chết khi bị giết. */
    public static final class Sleeper {
        public static void main(String[] args) throws Exception {
            Thread.sleep(120_000);
        }
    }

    private Process startOrphanWorker(long runId) throws Exception {
        Process process = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
                Sleeper.class.getName()).start();
        Path folder = directory.resolve("runs/" + runId);
        Files.createDirectories(folder);
        long started = process.toHandle().info().startInstant().map(java.time.Instant::toEpochMilli).orElseThrow();
        Files.writeString(folder.resolve(RunService.PID_FILE), Json.write(Json.obj("pid", process.pid(), "start_epoch_ms", started)));
        return process;
    }

    @Test
    void orphanRunningRunWithoutALiveWorkerIsClosedAsStopped() {
        stubCancelLookup("RUNNING", null);
        assertThat(runs.cancelRun(1, 42, 7)).isEqualTo("STOPPING");
        verify(db, timeout(5000)).update(eq("UPDATE simulation_runs SET status = 'STOPPED', error_message = ?, ended_at = ? WHERE id = ? AND status = 'RUNNING'"),
                eq("Cancelled by user"), any(), eq(42L));
    }

    @Test
    void cancellingAnOrphanKillsItsStillLiveWorkerBeforeClosingTheRun() throws Exception {
        runs.orphanGraceS = 1;
        Process worker = startOrphanWorker(42);
        try {
            stubCancelLookup("RUNNING", null);
            assertThat(runs.cancelRun(1, 42, 7)).isEqualTo("STOPPING");
            verify(db, timeout(15000)).update(eq("UPDATE simulation_runs SET status = 'STOPPED', error_message = ?, ended_at = ? WHERE id = ? AND status = 'RUNNING'"),
                    any(), any(), eq(42L));
            assertThat(worker.isAlive()).isFalse(); // run chỉ bị đóng sau khi worker đã chết
            assertThat(directory.resolve("runs/42/" + RunService.STOP_FLAG)).exists(); // đã xin dừng mềm trước khi giết
        } finally {
            worker.destroyForcibly();
        }
    }

    /** Giả worker CARLA: canh file cờ dừng như run_xosc.py, thấy cờ thì "dọn" rồi tự thoát mã 0. */
    public static final class FlagWatcher {
        public static void main(String[] args) throws Exception {
            Path flag = Path.of(args[0]).resolve(RunService.STOP_FLAG);
            for (int i = 0; i < 1200 && !Files.exists(flag); i++) {
                Thread.sleep(50);
            }
            System.exit(Files.exists(flag) ? 0 : 7);
        }
    }

    @Test
    void shuttingDownMidRunAsksTheWorkerToCleanUpBeforeKillingIt() throws Exception {
        Path folder = Files.createDirectories(directory.resolve("runs/42"));
        Process worker = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
                FlagWatcher.class.getName(), folder.toString()).start();
        try {
            Thread.currentThread().interrupt(); // như luồng chạy bị interrupt khi Spring tắt
            RunService.stopOnShutdown(worker, folder);

            assertThat(folder.resolve(RunService.STOP_FLAG)).exists();
            assertThat(worker.isAlive()).isFalse();
            assertThat(worker.exitValue()).as("worker tự thoát sau khi thấy cờ, không bị giết cứng").isZero();
            assertThat(Thread.interrupted()).as("giữ trạng thái interrupt cho Spring").isTrue();
        } finally {
            Thread.interrupted();
            worker.destroyForcibly();
        }
    }

    @Test
    void aPidThatNoLongerMatchesTheRecordedStartTimeIsNotTreatedAsOurWorker() throws Exception {
        Process other = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp", System.getProperty("java.class.path"),
                Sleeper.class.getName()).start();
        try {
            Path folder = directory.resolve("runs/42");
            Files.createDirectories(folder);
            // PID đang sống nhưng thời điểm khởi động ghi nhận khác: PID đã bị tiến trình khác dùng lại.
            Files.writeString(folder.resolve(RunService.PID_FILE), Json.write(Json.obj("pid", other.pid(), "start_epoch_ms", 1L)));
            assertThat(runs.stopOrphanWorker(42)).isFalse();
            assertThat(other.isAlive()).isTrue(); // không giết nhầm tiến trình lạ
        } finally {
            other.destroyForcibly();
        }
    }

    @Test
    void startupRecoveryRequeuesOrphansAndStopsTheirLiveWorkersFirst() throws Exception {
        runs.orphanGraceS = 1;
        Process worker = startOrphanWorker(42);
        try {
            doReturn(List.of(new Row(Json.obj("id", 42L)))).when(db).list(startsWith("SELECT id FROM simulation_runs WHERE status = 'RUNNING'"));
            doReturn(List.of(new Row(Json.obj("id", 42L)))).when(db).list(startsWith("SELECT id FROM simulation_runs WHERE status = 'PENDING'"));
            when(db.update(anyString(), any(Object[].class))).thenReturn(1);

            assertThat(runs.recoverUnfinished()).isEqualTo(1);

            assertThat(worker.isAlive()).isFalse();
            var order = inOrder(db, executor);
            order.verify(db).update(eq("UPDATE simulation_runs SET status = 'PENDING', started_at = NULL WHERE id = ? AND status = 'RUNNING'"), eq(42L));
            order.verify(executor).execute(any());
        } finally {
            worker.destroyForcibly();
        }
    }

    @Test
    void startupRecoveryNoLongerWaitsForTheTimeoutAgeOfAnOrphan() {
        doReturn(List.of(new Row(Json.obj("id", 7L)))).when(db).list(startsWith("SELECT id FROM simulation_runs WHERE status = 'RUNNING'"));
        doReturn(List.of()).when(db).list(startsWith("SELECT id FROM simulation_runs WHERE status = 'PENDING'"));
        runs.recoverUnfinished();
        verify(db).update(eq("UPDATE simulation_runs SET status = 'PENDING', started_at = NULL WHERE id = ? AND status = 'RUNNING'"), eq(7L));
    }

    @Test
    void finishedRunHasNothingToCancel() {
        for (String status : List.of("COMPLETED", "FAILED", "STOPPED")) {
            stubCancelLookup(status, null);
            assertThatThrownBy(() -> runs.cancelRun(1, 42, 7)).isInstanceOf(Vs.InvalidRequestException.class)
                    .hasMessageContaining(status);
        }
    }

    @Test
    void regressionRunsCannotBeCancelledOneByOne() {
        stubCancelLookup("PENDING", 9L);
        assertThatThrownBy(() -> runs.cancelRun(1, 42, 7)).isInstanceOf(Vs.InvalidRequestException.class)
                .hasMessageContaining("regression test");
        verify(db, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void cancellingAFamilyStopsEachActiveBaselineRunThroughTheSingleRunRules() {
        stubCancelLookup("PENDING", null);
        when(db.update(anyString(), any(Object[].class))).thenReturn(1);
        when(db.list(anyString(), any(Object[].class))).thenReturn(List.of(new Row(Json.obj("id", 41L)), new Row(Json.obj("id", 42L))));

        Map<String, Object> reply = runs.cancelFamilyRuns(1, 3, 7);

        assertThat(reply).containsEntry("stopped", 2).containsEntry("stopping", 0).containsEntry("scenario_id", 3L);
        // Chỉ run của chính họ, đang chờ/chạy, không thuộc regression/tối ưu; run chờ được hủy trước run đang chạy.
        verify(db).list(argThat((String sql) -> sql.contains("scenario_id = ?") && sql.contains("status IN ('PENDING','RUNNING')")
                && sql.contains("regression_test_id IS NULL") && sql.contains("optimization_trial_id IS NULL")
                && sql.contains("ORDER BY (status = 'RUNNING')")), eq(1L), eq(3L));
        verify(db, times(2)).update(startsWith("UPDATE simulation_runs SET status = 'STOPPED'"), any(Object[].class));
    }

    @Test
    void cancellingAFamilyCanBeRestrictedToCarlaWithoutTouchingOtherSimulators() {
        stubCancelLookup("PENDING", null);
        when(db.update(anyString(), any(Object[].class))).thenReturn(1);
        when(db.list(anyString(), any(Object[].class))).thenReturn(List.of(new Row(Json.obj("id", 41L))));

        Map<String, Object> reply = runs.cancelFamilyRuns(1, 3, 7, "carla");

        assertThat(reply).containsEntry("stopped", 1);
        verify(db).list(argThat((String sql) -> sql.contains("simulator_type = ?")
                && sql.contains("regression_test_id IS NULL") && sql.contains("optimization_trial_id IS NULL")), eq(1L), eq(3L), eq("CARLA"));
        verify(db).update(startsWith("UPDATE simulation_runs SET status = 'STOPPED'"), any(Object[].class));
    }

    @Test
    void cancellingAFamilyRejectsUnknownSimulator() {
        assertThatThrownBy(() -> runs.cancelFamilyRuns(1, 3, 7, "unknown"))
                .isInstanceOf(Vs.InvalidRequestException.class);
        verify(db, never()).list(anyString(), any(Object[].class));
        verify(db, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void activeRunsOfAFamilyListPendingBeforeRunningAndMarkRegressionRunsNotCancellable() {
        when(db.first(startsWith("SELECT id FROM scenarios"), any(Object[].class))).thenReturn(new Row(Json.obj("id", 3L)));
        Map<String, Object> config = Json.obj("ego_speed_kmh", 50.0, "trigger_distance_m", 25.0, "pedestrian_speed_mps", 1.5, "stops_at_curb", true,
                "weather", "CLEAR", "time_of_day", "DAY", "category", "CP_CROSSING");
        Map<String, Object> pending = new java.util.HashMap<>(Json.obj("id", 41L, "status", "PENDING", "scenario_version_id", 9L,
                "simulator_version", "vehicsim-kinematic-1.4", "aeb_mode", "ON", "purpose", "BASELINE", "run_config_json", Json.write(config)));
        pending.put("regression_test_id", null);
        pending.put("optimization_trial_id", null);
        Map<String, Object> regression = new java.util.HashMap<>(Json.obj("id", 43L, "status", "RUNNING", "scenario_version_id", 9L,
                "simulator_version", "vehicsim-kinematic-1.4", "aeb_mode", "ON", "purpose", "REGRESSION", "regression_test_id", 5L));
        regression.put("optimization_trial_id", null);
        regression.put("run_config_json", null);
        when(db.list(anyString(), any(Object[].class))).thenReturn(List.of(new Row(pending), new Row(regression)));

        List<Map<String, Object>> active = runs.activeFamilyRuns(1, 3);

        assertThat(active).extracting(m -> m.get("run_id")).containsExactly(41L, 43L);
        assertThat(active.get(0)).containsEntry("cancellable", true).containsEntry("blocked_by", null).containsEntry("status", "PENDING");
        assertThat((Map<String, Object>) active.get(0).get("variant")).containsEntry("ego_speed_kmh", 50.0).containsEntry("stops_at_curb", true)
                .doesNotContainKey("category");
        assertThat(active.get(1)).containsEntry("cancellable", false).containsEntry("blocked_by", "REGRESSION");
        verify(db).list(argThat((String sql) -> sql.contains("project_id = ? AND scenario_id = ?") && sql.contains("status IN ('PENDING','RUNNING')")
                && sql.contains("ORDER BY (status = 'RUNNING')")), eq(1L), eq(3L));
    }

    @Test
    void cancellingARegressionStopsOnlyItsOwnActiveRunsPendingFirst() {
        stubCancelLookup("PENDING", 5L);
        when(db.update(anyString(), any(Object[].class))).thenReturn(1);
        when(db.list(anyString(), any(Object[].class))).thenReturn(List.of(new Row(Json.obj("id", 41L, "status", "PENDING")),
                new Row(Json.obj("id", 42L, "status", "PENDING"))));

        Map<String, Object> reply = runs.cancelRegressionRuns(1, 5, 7);

        assertThat(reply).containsEntry("stopped", 2).containsEntry("stopping", 0);
        // Chỉ run gắn regression_test_id của test (run baseline bổ sung chạy tiếp), trong đúng project; run chờ trước run đang chạy.
        verify(db).list(argThat((String sql) -> sql.contains("project_id = ? AND regression_test_id = ?") && sql.contains("status IN ('PENDING','RUNNING')")
                && sql.contains("ORDER BY (status = 'RUNNING')")), eq(1L), eq(5L));
        verify(db, times(2)).update(startsWith("UPDATE simulation_runs SET status = 'STOPPED'"), any(Object[].class));
    }

    @Test
    void activeRunsOfAFamilyOfAnotherProjectIsNotFound() {
        when(db.first(startsWith("SELECT id FROM scenarios"), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> runs.activeFamilyRuns(2, 3)).isInstanceOf(Vs.NotFoundException.class);
        verify(db, never()).list(anyString(), any(Object[].class));
    }

    @Test
    void cancellingAFamilyOfAnotherProjectIsNotFoundAndTouchesNothing() {
        when(db.first(startsWith("SELECT id FROM scenarios"), any(Object[].class))).thenReturn(null);
        assertThatThrownBy(() -> runs.cancelFamilyRuns(2, 3, 7)).isInstanceOf(Vs.NotFoundException.class);
        verify(db, never()).list(anyString(), any(Object[].class));
        verify(db, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void cancelOnlyFindsRunsOfTheCallersProject() {
        when(db.first(anyString(), any(Object[].class))).thenReturn(null);
        doAnswer(call -> ((org.springframework.transaction.support.TransactionCallback<?>) call.getArgument(0)).doInTransaction(null))
                .when(tx).execute(any());
        assertThatThrownBy(() -> runs.cancelRun(2, 42, 7)).isInstanceOf(Vs.NotFoundException.class);
    }

    @Test
    void duplicateDispatchDoesNotEraseTheLiveThreadsOwnership() throws Exception {
        // Luồng A giữ run 42 (đang chạy); luồng B dispatch trùng cùng id rồi trả về ngay mà không động tới dấu của A.
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            started.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return false; // không nhận được run: luồng A kết thúc sau khi được thả
        }).when(tx).execute(any());
        var holder = new Thread(() -> runs.executeRun(42L));
        holder.start();
        assertThat(started.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        runs.executeRun(42L); // luồng trùng: phải thoát sớm
        verify(tx, times(1)).execute(any());

        stubRunning42();
        doAnswer(call -> ((org.springframework.transaction.support.TransactionCallback<?>) call.getArgument(0)).doInTransaction(null))
                .when(tx).execute(any());
        assertThat(runs.cancelRun(1, 42, 7)).isEqualTo("STOPPING"); // A vẫn là chủ run => hủy được
        release.countDown();
        holder.join(5000);
    }

    private void stubRunning42() {
        var row = new java.util.HashMap<String, Object>(Json.obj("id", 42L, "status", "RUNNING"));
        row.put("regression_test_id", null);
        row.put("optimization_trial_id", null);
        when(db.first(eq("SELECT id, status, regression_test_id, optimization_trial_id FROM simulation_runs WHERE id = ? AND project_id = ?"),
                any(Object[].class))).thenReturn(new Row(row));
    }

    @Test
    @SuppressWarnings("unchecked")
    void cancelledRunWaitingForCarlaReturnsBeforeLockReleaseAndNeverStartsWorker() throws Exception {
        var lockField = RunService.class.getDeclaredField("CARLA_LOCK");
        lockField.setAccessible(true);
        var lock = (java.util.concurrent.locks.ReentrantLock) lockField.get(null);
        var executingField = RunService.class.getDeclaredField("executing");
        executingField.setAccessible(true);
        var executing = (java.util.Set<Long>) executingField.get(runs);
        var workerMethod = RunService.class.getDeclaredMethod("runWorker", Row.class, Map.class);
        workerMethod.setAccessible(true);
        var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var run = new Row(Json.obj("id", 42L, "simulator_version", "carla-0.9.16-xosc17"));
        var worker = new Thread(() -> {
            try { workerMethod.invoke(runs, run, Map.of()); }
            catch (java.lang.reflect.InvocationTargetException e) { failure.set(e.getCause()); }
            catch (Throwable e) { failure.set(e); }
        });
        stubRunning42();
        doAnswer(call -> ((org.springframework.transaction.support.TransactionCallback<?>) call.getArgument(0)).doInTransaction(null))
                .when(tx).execute(any());
        executing.add(42L);
        lock.lock();
        try {
            worker.start();
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (!lock.hasQueuedThread(worker) && System.nanoTime() < deadline) Thread.sleep(10);
            assertThat(lock.hasQueuedThread(worker)).isTrue();
            assertThat(runs.cancelRun(1, 42, 7)).isEqualTo("STOPPING");
            worker.join(3000);
            assertThat(worker.isAlive()).as("run hủy phải thoát trước khi CARLA được thả").isFalse();
            assertThat(failure.get()).isNotNull();
            assertThat(failure.get().getClass().getSimpleName()).isEqualTo("RunCancelledException");
            verify(props, never()).carlaCommand();
            assertThat(Files.exists(directory.resolve("runs/42"))).isFalse();
        } finally {
            lock.unlock();
            worker.join(5000);
            executing.remove(42L);
        }
    }

    @Test
    void runListIsFilteredByTheViewScope() {
        runs.carlaRuns(com.vsos.backend.security.RunViewScope.own(9, 18));
        runs.carlaRuns(com.vsos.backend.security.RunViewScope.all());
        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<Object[]> args = org.mockito.ArgumentCaptor.forClass(Object[].class);
        verify(db, atLeast(2)).list(sql.capture(), args.capture());
        int n = sql.getAllValues().size();
        assertThat(sql.getAllValues().get(n - 2)).contains("project_id = ?").contains("created_by_user_id = ?");
        assertThat(args.getAllValues().get(n - 2)).containsExactly(9L, 18L);
        assertThat(sql.getAllValues().get(n - 1)).doesNotContain("project_id = ?").doesNotContain("created_by_user_id = ?");
        assertThat(args.getAllValues().get(n - 1)).isEmpty();
    }

    @Test
    void experiencerCannotOpenARunSomeoneElseStarted() {
        when(db.first(contains("created_by_user_id = ?"), any(Object[].class))).thenReturn(null);
        var other = com.vsos.backend.security.RunViewScope.own(1, 18);
        assertThatThrownBy(() -> runs.carlaVideo(other, 42)).isInstanceOf(Vs.NotFoundException.class);
        assertThatThrownBy(() -> runs.carlaVideoUrl(other, 42, false)).isInstanceOf(Vs.NotFoundException.class);
        assertThatThrownBy(() -> runs.carlaFile(other, 42, "frames.csv")).isInstanceOf(Vs.NotFoundException.class);
    }

    @Test
    void adminLookupDoesNotRestrictByProject() {
        assertThatThrownBy(() -> runs.carlaFile(com.vsos.backend.security.RunViewScope.all(), 42, "frames.csv"))
                .as("run có nhưng chưa có tệp").isInstanceOf(Vs.NotFoundException.class);
        verify(db).first(argThat((String q) -> q.contains("FROM simulation_runs WHERE id = ?") && !q.contains("project_id")), any(Object[].class));
    }

    @Test
    void adminProjectPickerListsOnlyProjectsThatHaveCarlaRuns() {
        runs.carlaRunProjects();
        org.mockito.ArgumentCaptor<String> sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(db, atLeastOnce()).list(sql.capture(), any(Object[].class));
        assertThat(sql.getValue()).contains("simulator_type = 'CARLA'").contains("GROUP BY p.id");
    }
}
