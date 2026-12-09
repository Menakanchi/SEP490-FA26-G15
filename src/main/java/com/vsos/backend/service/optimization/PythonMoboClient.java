package com.vsos.backend.service.optimization;

import com.vsos.backend.common.Json;
import com.vsos.backend.config.MoboProperties;
import com.vsos.core.mobo.MoboProposal;
import com.vsos.core.mobo.MoboTrial;
import com.vsos.core.mobo.ParameterBounds;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Cầu nối tiến trình nền Python chạy 100% thư viện BoTorch ({@code mobo/bridge.py}, giao thức {@code vsos-mobo/1}).
 *
 * <p>Giữ sống một tiến trình Python duy nhất để chỉ {@code import torch/botorch} một lần lúc khởi chạy,
 * tránh tốn vài giây khởi động lại ở mỗi trial. Tự đóng khi backend dừng.</p>
 */
@Component
public class PythonMoboClient {

    private static final Logger log = LoggerFactory.getLogger(PythonMoboClient.class);

    private final MoboProperties props;
    private final Path workingDir;
    private final ExecutorService readerPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vsos-mobo-botorch-reader");
        t.setDaemon(true);
        return t;
    });

    private Process process;
    private BufferedWriter stdin;
    private BufferedReader stdout;

    @Autowired
    public PythonMoboClient(MoboProperties props) {
        this(props, Path.of("").toAbsolutePath().normalize());
    }

    PythonMoboClient(MoboProperties props, Path workingDir) {
        this.props = props;
        this.workingDir = workingDir;
    }

    /** Gửi các trial đã hoàn thành sang BoTorch và nhận bộ 4 tham số AEB đề xuất cho trial kế tiếp. */
    public synchronized MoboProposal propose(ParameterBounds bounds, List<MoboTrial> trials, int nInitialPoints, long seed) {
        Map<String, Object> boundsMap = new LinkedHashMap<>();
        for (String key : ParameterBounds.PARAM_KEYS) {
            boundsMap.put(key, List.of(bounds.lower(key), bounds.upper(key)));
        }
        List<Map<String, Object>> trialList = new ArrayList<>(trials.size());
        for (MoboTrial t : trials) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("trial_number", t.number());
            item.put("params", t.params());
            item.put("rms_jerk", t.rmsJerk());
            item.put("impact_speed", t.impactSpeed());
            item.put("stopping_distance", t.stoppingDistance());
            item.put("constraint_violated", t.constraintViolated());
            trialList.add(item);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("bounds", boundsMap);
        payload.put("n_initial_points", nInitialPoints);
        payload.put("seed", seed);
        payload.put("trials", trialList);

        Map<String, Object> response = sendWithRetry(Map.of("cmd", "propose", "payload", payload));
        if (!Boolean.TRUE.equals(response.get("ok"))) {
            throw new IllegalStateException("BoTorch MOBO error: " + response.get("error"));
        }

        Map<String, Object> result = Json.asMap(response.get("result"));
        Map<String, Object> rawParams = Json.asMap(result.get("proposed_params"));
        Map<String, Double> proposedParams = new LinkedHashMap<>();
        for (String key : ParameterBounds.PARAM_KEYS) {
            Object val = rawParams.get(key);
            if (!(val instanceof Number num)) {
                throw new IllegalStateException("BoTorch missing numeric parameter: " + key);
            }
            proposedParams.put(key, num.doubleValue());
        }

        String samplingSource = String.valueOf(result.get("sampling_source"));
        Double acquisitionValue = result.get("acquisition_value") instanceof Number n ? n.doubleValue() : null;
        List<Integer> paretoNumbers = new ArrayList<>();
        if (result.get("pareto_trial_numbers") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Number n) {
                    paretoNumbers.add(n.intValue());
                }
            }
        }
        return new MoboProposal(proposedParams, samplingSource, acquisitionValue, paretoNumbers);
    }

    /** Kiểm tra cầu nối BoTorch còn sống và sẵn sàng. */
    public synchronized Map<String, Object> ping() {
        return sendWithRetry(Map.of("cmd", "ping"));
    }

    private Map<String, Object> sendWithRetry(Map<String, Object> request) {
        try {
            return sendOnce(request);
        } catch (IOException firstFailure) {
            log.warn("BoTorch bridge disconnected ({}), restarting once", firstFailure.getMessage());
            stopProcess();
            try {
                return sendOnce(request);
            } catch (IOException secondFailure) {
                stopProcess();
                throw new IllegalStateException(
                        "Failed to communicate with BoTorch MOBO worker (" + resolvePython() + " " + resolveScript()
                                + "): " + secondFailure.getMessage(),
                        secondFailure);
            }
        }
    }

    private Map<String, Object> sendOnce(Map<String, Object> request) throws IOException {
        ensureRunning();
        String line = Json.write(request);
        stdin.write(line);
        stdin.newLine();
        stdin.flush();

        int timeout = props.timeoutSeconds() > 0 ? props.timeoutSeconds() : 60;
        Future<String> future = readerPool.submit(() -> stdout.readLine());
        String reply;
        try {
            reply = future.get(timeout, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            stopProcess();
            throw new IllegalStateException("BoTorch MOBO timed out after " + timeout + "s", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for BoTorch MOBO", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw new IllegalStateException("BoTorch MOBO read failed", e.getCause());
        }
        if (reply == null) {
            throw new IOException("BoTorch bridge closed stdout unexpectedly");
        }
        return Json.parseMap(reply);
    }

    private void ensureRunning() throws IOException {
        if (process != null && process.isAlive()) {
            return;
        }
        Path scriptPath = resolveScript();
        if (!Files.isRegularFile(scriptPath)) {
            throw new IOException("MOBO bridge script not found: " + scriptPath);
        }
        String pythonBin = resolvePython();
        ProcessBuilder pb = new ProcessBuilder(pythonBin, "-u", scriptPath.toString());
        pb.directory(workingDir.toFile());
        Process started = pb.start();
        drainStderr(started);
        this.process = started;
        this.stdin = new BufferedWriter(new OutputStreamWriter(started.getOutputStream(), StandardCharsets.UTF_8));
        this.stdout = new BufferedReader(new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8));
        log.info("Started persistent BoTorch MOBO worker: {} {}", pythonBin, scriptPath);
    }

    private void drainStderr(Process p) {
        Thread errThread = new Thread(() -> {
            try (BufferedReader err = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = err.readLine()) != null) {
                    log.warn("[mobo-botorch] {}", line);
                }
            } catch (IOException ignored) {
                // Process exited.
            }
        }, "vsos-mobo-botorch-stderr");
        errThread.setDaemon(true);
        errThread.start();
    }

    String resolvePython() {
        if (props.python() != null && !props.python().isBlank()) {
            return props.python().trim();
        }
        Path unixVenv = workingDir.resolve("mobo/.venv/bin/python");
        if (Files.isExecutable(unixVenv)) {
            return unixVenv.toString();
        }
        Path winVenv = workingDir.resolve("mobo/.venv/Scripts/python.exe");
        if (Files.isRegularFile(winVenv)) {
            return winVenv.toString();
        }
        return "python3";
    }

    Path resolveScript() {
        String configured = (props.script() == null || props.script().isBlank()) ? "mobo/bridge.py" : props.script().trim();
        Path p = Path.of(configured);
        return p.isAbsolute() ? p : workingDir.resolve(p).normalize();
    }

    private void stopProcess() {
        try {
            if (stdin != null) {
                stdin.close();
            }
        } catch (IOException ignored) {
        }
        if (process != null) {
            process.destroyForcibly();
        }
        process = null;
        stdin = null;
        stdout = null;
    }

    @PreDestroy
    public synchronized void close() {
        stopProcess();
        readerPool.shutdownNow();
    }
}
