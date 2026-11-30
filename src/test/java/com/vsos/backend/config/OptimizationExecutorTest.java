package com.vsos.backend.config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OptimizationExecutorTest {
    @Test
    void campaignDoesNotOccupyOrdinarySimulationQueue() throws Exception {
        VehicSimConfig config = new VehicSimConfig();
        VehicSimProperties props = new VehicSimProperties("carla", "", "", "", "async", 60, 1, "", "", false, 1, 1);
        ThreadPoolTaskExecutor campaign = (ThreadPoolTaskExecutor) config.optimizationExecutor();
        ThreadPoolTaskExecutor simulation = (ThreadPoolTaskExecutor) config.simulationExecutor(props);
        campaign.initialize();
        simulation.initialize();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch ordinaryRun = new CountDownLatch(1);
        try {
            campaign.execute(() -> {
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            simulation.execute(ordinaryRun::countDown);
            assertTrue(ordinaryRun.await(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            campaign.shutdown();
            simulation.shutdown();
        }
    }
}
