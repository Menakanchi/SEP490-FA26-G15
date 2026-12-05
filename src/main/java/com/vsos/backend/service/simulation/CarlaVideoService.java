package com.vsos.backend.service.simulation;

import com.vsos.backend.common.Vs;
import com.vsos.backend.repository.common.Db;
import com.vsos.backend.repository.common.Row;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Ghép video xem lại của run CARLA <b>sau khi đã trả khóa CARLA</b> (exec plan 2026-12-05-chay-song-song-carla, giai đoạn 1).
 *
 * <p>Worker chạy {@code run_xosc.py --defer-video}: giữ ảnh camera và ghi nhịp ảnh vào {@code lifecycle.json}. Ở đây gọi
 * {@code worker/make_video.py <thư mục run> --background} trên pool {@code videoExecutor} một luồng, tải lên object storage nếu có, rồi ghi
 * {@code simulation_artifacts}. Video chỉ để xem lại, không nằm trong {@code result.json} nên không đổi identity run; lỗi ở đây chỉ ghi log,
 * không bao giờ đổi trạng thái run.
 */
@Slf4j
@Service
public class CarlaVideoService {
    /** Log của {@code make_video.py}, nằm cạnh {@code simulator.log} trong thư mục run. */
    static final String LOG_FILE = "video.log";
    /** Ghép + vẽ số liệu cho một lượt vài giây; ffmpeg tự giới hạn 120 s trong make_video.py. */
    static final int TOOL_TIMEOUT_S = 300;

    /** Chạy công cụ ghép video; tách ra để test không cần Python/ffmpeg. Trả mã thoát. */
    @FunctionalInterface
    interface ToolRunner {
        int run(List<String> command, Path log, int timeoutS) throws IOException, InterruptedException;
    }

    private final Db db;
    private final TransactionTemplate tx;
    private final TaskExecutor executor;
    private final Set<Long> pending = ConcurrentHashMap.newKeySet();
    private CarlaVideoStorage storage;
    private ToolRunner runner = CarlaVideoService::runTool;

    public CarlaVideoService(Db db, TransactionTemplate tx, @Qualifier("videoExecutor") TaskExecutor executor) {
        this.db = db;
        this.tx = tx;
        this.executor = executor;
    }

    @Autowired(required = false)
    void setStorage(CarlaVideoStorage storage) {
        this.storage = storage;
    }

    CarlaVideoService useRunner(ToolRunner runner) {
        this.runner = runner;
        return this;
    }

    /** Run đang chờ hoặc đang ghép video (giao diện báo "đang ghép" thay vì "thiếu ffmpeg"). */
    public boolean pending(long runId) {
        return pending.contains(runId);
    }

    /**
     * Đưa run vào hàng đợi ghép video. Bỏ qua khi thư mục run không còn ảnh camera (không ghi camera, hoặc worker đã tự ghép) hoặc run đang
     * có trong hàng đợi. {@code tool} là lệnh gọi make_video.py (Python + đường dẫn script), chưa gồm thư mục run.
     *
     * @return true nếu đã đưa vào hàng đợi
     */
    public boolean schedule(long runId, long attempt, Path runDir, List<String> tool) {
        if (tool.isEmpty() || !hasFrames(runDir) || !pending.add(runId)) {
            return false;
        }
        try {
            executor.execute(() -> {
                try {
                    build(runId, attempt, runDir, tool);
                } finally {
                    pending.remove(runId);
                }
            });
            return true;
        } catch (RuntimeException e) {
            pending.remove(runId);
            log.warn("Không đưa được video của run {} vào hàng đợi: {}", runId, e.getMessage());
            return false;
        }
    }

    /** Ghép, lưu và gắn video cho đúng lần chạy {@code attempt}; run bị chạy lại/xoá trong lúc chờ thì không gắn. */
    void build(long runId, long attempt, Path runDir, List<String> tool) {
        Path video = runDir.resolve(RunService.VIDEO_FILE);
        try {
            if (!hasFrames(runDir) || !stillCurrent(runId, attempt)) {
                return;
            }
            List<String> command = new ArrayList<>(tool);
            command.add(runDir.toString());
            command.add("--background");
            int code = runner.run(command, runDir.resolve(LOG_FILE), TOOL_TIMEOUT_S);
            if (!Files.isRegularFile(video)) {
                log.warn("Không ghép được video của run {} (mã {}); xem {}", runId, code, runDir.resolve(LOG_FILE));
                return;
            }
            attach(runId, attempt, video);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            log.warn("Ghép video của run {} lỗi; ảnh camera vẫn được giữ", runId, e);
        }
    }

    private boolean stillCurrent(long runId, long attempt) {
        Row run = db.first("SELECT status, attempt FROM simulation_runs WHERE id = ?", runId);
        return run != null && "COMPLETED".equals(run.str("status")) && run.lng("attempt") == attempt && !hasVideoArtifact(runId);
    }

    private boolean hasVideoArtifact(long runId) {
        Object count = db.scalar("SELECT COUNT(*) FROM simulation_artifacts WHERE simulation_run_id = ? AND artifact_type = 'VIDEO_MP4'", runId);
        return count instanceof Number n && n.longValue() > 0;
    }

    void attach(long runId, long attempt, Path video) throws IOException {
        long size = Files.size(video);
        String location = store(runId, video);
        Boolean attached = tx.execute(status -> {
            // Khóa dòng run: không gắn video vào run vừa bị đưa về PENDING để chạy lại hoặc đã bị xoá trong lúc ghép.
            Row run = db.first("SELECT status, attempt FROM simulation_runs WHERE id = ? FOR UPDATE", runId);
            if (run == null || !"COMPLETED".equals(run.str("status")) || run.lng("attempt") != attempt || hasVideoArtifact(runId)) {
                return false;
            }
            db.insert("INSERT INTO simulation_artifacts (simulation_run_id, artifact_type, file_name, storage_url, mime_type, file_size_bytes, created_date) "
                    + "VALUES (?,?,?,?,?,?,?)", runId, "VIDEO_MP4", RunService.VIDEO_FILE, location, "video/mp4", size, Vs.now());
            return true;
        });
        if (!Boolean.TRUE.equals(attached)) {
            log.info("Bỏ video của run {}: run đã đổi trạng thái, chạy lại hoặc đã có video trong lúc ghép", runId);
            return;
        }
        if (storage != null && storage.matches(runId, location)) {
            // Đã commit metadata trỏ tới object storage: bản local không còn cần (giống luồng video do worker tự ghép).
            Files.deleteIfExists(video);
        }
    }

    private String store(long runId, Path video) {
        if (storage != null && storage.enabled()) {
            try {
                return storage.upload(runId, video);
            } catch (RuntimeException e) {
                log.error("Không tải được video CARLA của run {} lên object storage; giữ bản local", runId, e);
            }
        }
        return video.toString();
    }

    static boolean hasFrames(Path runDir) {
        Path camera = runDir.resolve("sensors").resolve("camera");
        if (!Files.isDirectory(camera)) {
            return false;
        }
        try (var files = Files.list(camera)) {
            return files.anyMatch(p -> p.getFileName().toString().matches(RunService.CAMERA_FRAME_NAME));
        } catch (IOException e) {
            return false;
        }
    }

    private static int runTool(List<String> command, Path log, int timeoutS) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile());
        builder.environment().put("PYTHONIOENCODING", "utf-8");
        Process process = builder.start();
        if (!process.waitFor(timeoutS, TimeUnit.SECONDS)) {
            process.descendants().forEach(ProcessHandle::destroyForcibly);  // ffmpeg con của make_video.py
            process.destroyForcibly();
            process.waitFor(10, TimeUnit.SECONDS);
            throw new IOException("make_video.py quá " + timeoutS + " s, đã dừng");
        }
        return process.exitValue();
    }
}
