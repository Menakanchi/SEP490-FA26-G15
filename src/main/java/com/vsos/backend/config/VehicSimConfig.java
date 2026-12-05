package com.vsos.backend.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import com.vsos.backend.service.simulation.RunService;

/** Luồng chạy mô phỏng nền và việc nhặt lại run bỏ dở khi khởi động (thay cho hàng đợi Celery ở backend cũ). */
@Slf4j
@Configuration
public class VehicSimConfig {

    /** CARLA chỉ có một server/GPU nên luôn chạy lần lượt; bộ động học nhẹ nên chạy song song. */
    @Bean(name = "simulationExecutor")
    public TaskExecutor simulationExecutor(VehicSimProperties props) {
        int size = "carla".equals(props.simulator()) || "carla-xosc".equals(props.simulator()) ? 1 : Math.max(1, props.runConcurrency());
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(size);
        executor.setMaxPoolSize(size);
        executor.setQueueCapacity(100_000);
        executor.setThreadNamePrefix("vs-sim-");
        executor.setDaemon(true);
        return executor;
    }

    /** Campaign orchestration must not occupy the queue used by ordinary simulation runs. */
    @Bean(name = "optimizationExecutor")
    public TaskExecutor optimizationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100_000);
        executor.setThreadNamePrefix("vs-optimization-");
        executor.setDaemon(true);
        return executor;
    }

    /**
     * Ghép video xem lại của run CARLA sau khi đã trả khóa CARLA (worker chạy {@code --defer-video}), để lượt kế tiếp không chờ ffmpeg
     * và upload. Một luồng: ffmpeg chạy song song với lượt CARLA đang chạy, không để nhiều bản ghép cùng lúc giành CPU của nó.
     */
    @Bean(name = "videoExecutor")
    public TaskExecutor videoExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(100_000);
        executor.setThreadNamePrefix("vs-video-");
        executor.setDaemon(true);
        return executor;
    }

    /**
     * Gửi mail OTP chạy nền trên pool riêng. Trước đây {@code @Async} dùng chung {@code simulationExecutor}
     * (1 luồng khi chạy CARLA, hàng đợi 100 000), nên mã xác minh phải xếp sau mọi lượt mô phỏng đang chờ.
     */
    @Bean(name = "mailExecutor")
    public TaskExecutor mailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("vs-mail-");
        executor.setDaemon(true);
        return executor;
    }

    /** Bounded provisioning pool: long SMTP deliveries must not occupy the OTP pool. */
    @Bean(name = "accountDeliveryExecutor")
    public TaskExecutor accountDeliveryExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("vs-account-mail-");
        executor.setDaemon(true);
        // An event is only a wake-up; durable PENDING rows will be polled if the pool is full.
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
        return executor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverUnfinishedRuns(ApplicationReadyEvent event) {
        VehicSimProperties props = event.getApplicationContext().getBean(VehicSimProperties.class);
        try {
            // Ghép bù video bị bỏ dở khi backend tắt; không dùng CARLA nên chạy cả khi tắt nhặt lại run.
            int videos = event.getApplicationContext().getBean(RunService.class).recoverVideos();
            if (videos > 0) {
                log.info("Đã đưa {} video CARLA chưa ghép vào hàng đợi", videos);
            }
        } catch (RuntimeException e) {
            log.warn("Không nhặt lại được video CARLA chưa ghép: {}", e.getMessage());
        }
        if (!props.recoverOnStartup()) {
            return;
        }
        try {
            int n = event.getApplicationContext().getBean(RunService.class).recoverUnfinished();
            if (n > 0) {
                log.info("Đã đưa {} run bỏ dở trở lại hàng đợi", n);
            }
        } catch (RuntimeException e) {
            log.warn("Không nhặt lại được run bỏ dở: {}", e.getMessage());
        }
    }
}
