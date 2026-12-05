package com.vsos.backend.service.simulation;

import com.vsos.backend.common.Json;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Video ghép sau khi trả khóa CARLA (exec plan 2026-12-05-chay-song-song-carla, giai đoạn 1): không cần Python, ffmpeg hay DB. */
class CarlaVideoServiceTest {
    private static final List<String> TOOL = List.of("python", "worker/make_video.py");

    private Db db;
    private final List<Runnable> queued = new ArrayList<>();
    private final List<List<String>> commands = new ArrayList<>();
    private CarlaVideoService videos;
    @TempDir Path runDir;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        db = mock(Db.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(call -> ((TransactionCallback<Object>) call.getArgument(0)).doInTransaction(null));
        TaskExecutor executor = queued::add;
        currentRun("COMPLETED", 1L);
        when(db.scalar(startsWith("SELECT COUNT(*) FROM simulation_artifacts"), any(Object[].class))).thenReturn(0L);
        videos = new CarlaVideoService(db, tx, executor).useRunner((command, log, timeout) -> {
            commands.add(command);
            Files.write(runDir.resolve(RunService.VIDEO_FILE), new byte[]{1, 2, 3});  // make_video.py ghép xong
            return 0;
        });
        Path camera = Files.createDirectories(runDir.resolve("sensors/camera"));
        Files.write(camera.resolve("104029731.png"), new byte[]{1});
    }

    private void currentRun(String status, long attempt) {
        when(db.first(startsWith("SELECT status, attempt FROM simulation_runs"), any(Object[].class)))
                .thenReturn(new Row(Json.obj("status", status, "attempt", attempt)));
    }

    private void runQueued() {
        List<Runnable> jobs = new ArrayList<>(queued);
        queued.clear();
        jobs.forEach(Runnable::run);
    }

    @Test
    void encodingWaitsInItsOwnQueueAndIsReportedAsPendingUntilDone() {
        assertThat(videos.schedule(42, 1, runDir, TOOL)).isTrue();
        assertThat(videos.schedule(42, 1, runDir, TOOL)).as("không xếp hai lần cùng một run").isFalse();
        assertThat(videos.pending(42)).isTrue();
        assertThat(commands).as("chưa chạy trên luồng giữ khóa CARLA").isEmpty();
        runQueued();
        assertThat(videos.pending(42)).isFalse();
        assertThat(commands).containsExactly(List.of("python", "worker/make_video.py", runDir.toString(), "--background"));
        verify(db).insert(startsWith("INSERT INTO simulation_artifacts"), eq(42L), eq("VIDEO_MP4"), eq(RunService.VIDEO_FILE),
                eq(runDir.resolve(RunService.VIDEO_FILE).toString()), eq("video/mp4"), eq(3L), any());
    }

    @Test
    void runsWithoutCameraFramesAreNotQueued() throws Exception {
        Files.delete(runDir.resolve("sensors/camera/104029731.png"));
        Files.write(runDir.resolve("sensors/camera/notes.txt"), new byte[]{1});
        assertThat(videos.schedule(42, 1, runDir, TOOL)).isFalse();
        assertThat(videos.schedule(42, 1, runDir.resolve("absent"), TOOL)).isFalse();
        assertThat(videos.schedule(42, 1, runDir, List.of())).as("CARLA chưa cấu hình").isFalse();
        assertThat(queued).isEmpty();
    }

    @Test
    void aRunThatWasRetriedOrRemovedBeforeEncodingIsLeftAlone() {
        videos.schedule(42, 1, runDir, TOOL);
        currentRun("RUNNING", 2L);  // đã bị đưa về PENDING và chạy lại: video thuộc lần chạy cũ
        runQueued();
        assertThat(commands).isEmpty();
        when(db.first(startsWith("SELECT status, attempt FROM simulation_runs"), any(Object[].class))).thenReturn(null);  // run đã xoá
        videos.schedule(42, 1, runDir, TOOL);
        runQueued();
        assertThat(commands).isEmpty();
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    void aRunRetriedWhileEncodingKeepsNoVideoOfTheOldAttempt() {
        videos.useRunner((command, log, timeout) -> {
            currentRun("PENDING", 1L);
            Files.write(runDir.resolve(RunService.VIDEO_FILE), new byte[]{1});
            return 0;
        });
        videos.schedule(42, 1, runDir, TOOL);
        runQueued();
        verify(db, never()).insert(anyString(), any(Object[].class));
    }

    @Test
    void aFailedEncodingRecordsNothingAndKeepsTheFrames() {
        videos.useRunner((command, log, timeout) -> 1);
        videos.schedule(42, 1, runDir, TOOL);
        runQueued();
        verify(db, never()).insert(anyString(), any(Object[].class));
        assertThat(runDir.resolve("sensors/camera/104029731.png")).exists();
        assertThat(videos.pending(42)).isFalse();
    }

    @Test
    void uploadedVideoReplacesTheLocalCopyOnlyAfterTheArtifactIsRecorded() {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        when(storage.enabled()).thenReturn(true);
        when(storage.upload(eq(42L), any(Path.class))).thenReturn("s3://bucket/runs/42/video.mp4");
        when(storage.matches(42L, "s3://bucket/runs/42/video.mp4")).thenReturn(true);
        videos.setStorage(storage);
        videos.schedule(42, 1, runDir, TOOL);
        runQueued();
        verify(db).insert(startsWith("INSERT INTO simulation_artifacts"), eq(42L), eq("VIDEO_MP4"), eq(RunService.VIDEO_FILE),
                eq("s3://bucket/runs/42/video.mp4"), eq("video/mp4"), eq(3L), any());
        assertThat(runDir.resolve(RunService.VIDEO_FILE)).doesNotExist();
    }

    @Test
    void aFailedUploadKeepsTheLocalVideo() {
        CarlaVideoStorage storage = mock(CarlaVideoStorage.class);
        when(storage.enabled()).thenReturn(true);
        when(storage.upload(eq(42L), any(Path.class))).thenThrow(new IllegalStateException("network"));
        videos.setStorage(storage);
        videos.schedule(42, 1, runDir, TOOL);
        runQueued();
        verify(db).insert(startsWith("INSERT INTO simulation_artifacts"), eq(42L), eq("VIDEO_MP4"), eq(RunService.VIDEO_FILE),
                eq(runDir.resolve(RunService.VIDEO_FILE).toString()), eq("video/mp4"), eq(3L), any());
        assertThat(runDir.resolve(RunService.VIDEO_FILE)).exists();
    }
}
