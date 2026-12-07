
package com.phoenix.core.monitoring;

import com.phoenix.core.config.RecoveryConfiguration;
import com.phoenix.core.failure.AutomatedFailureDetector;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.recovery.RecoveryCoordinator;
import com.phoenix.core.recovery.RecoveryEngine;
import com.phoenix.core.recovery.RecoveryResult;
import com.phoenix.core.recovery.RecoveryStatus;
import com.phoenix.core.recovery.RecoveryTracker;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class MonitoringSchedulerTest {

    private ServiceRegistry registry;

    private RecoveryEngine engine;

    private RecoveryCoordinator coordinator;

    private AutomatedFailureDetector detector;

    private MonitoringScheduler scheduler;

    private AtomicBoolean healthy;

    private AtomicInteger recoveryCalls;

    private AtomicInteger probeCalls;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        engine = new RecoveryEngine();

        healthy = new AtomicBoolean(true);

        recoveryCalls = new AtomicInteger();

        probeCalls = new AtomicInteger();

        coordinator = new RecoveryCoordinator(
                registry,
                engine,
                new RecoveryTracker(
                        RecoveryConfiguration.defaults()
                )
        );

        detector = new AutomatedFailureDetector(
                registry,
                new HeartbeatMonitor(registry, 15000),
                new ActiveHealthChecker(
                        registry,
                        service -> {

                            probeCalls.incrementAndGet();

                            return healthy.get();
                        }
                )
        );

        engine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    recoveryCalls.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Recovered"
                    );
                }
        );

        scheduler = new MonitoringScheduler(
                registry,
                detector,
                coordinator,
                Duration.ofMillis(20)
        );
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        scheduler.close();

        assertTrue(
                scheduler.awaitTermination(
                        Duration.ofSeconds(5)
                )
        );
    }

    private ServiceInstance register(String serviceId) {

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        "payment",
                        "localhost",
                        8081
                );

        service.setStatus(ServiceStatus.HEALTHY);

        registry.register(service);

        return service;
    }

    private void await(CountDownLatch latch) {

        try {

            if (!latch.await(5, TimeUnit.SECONDS)) {

                throw new AssertionError(
                        "Timed out waiting for monitoring"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(exception);
        }
    }

    @Test
    void shouldInitiallyBeStopped() {

        assertFalse(scheduler.isRunning());

        assertFalse(scheduler.isClosed());

        assertEquals(0, scheduler.getCompletedCycles());
    }

    @Test
    void shouldCompleteCycleWithoutRegisteredServices() {

        assertTrue(scheduler.runCycle());

        assertEquals(1, scheduler.getCompletedCycles());

        assertEquals(0, scheduler.getProcessedServices());
    }

    @Test
    void shouldMonitorHealthyService() {

        register("payment-1");

        assertTrue(scheduler.runCycle());

        assertEquals(1, probeCalls.get());

        assertEquals(0, recoveryCalls.get());

        assertEquals(1, scheduler.getProcessedServices());
    }

    @Test
    void shouldAutomaticallyRecoverUnhealthyService() {

        register("payment-1");

        healthy.set(false);

        assertTrue(scheduler.runCycle());

        assertEquals(1, recoveryCalls.get());

        assertEquals(1, scheduler.getDetectedFailures());

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .successfulAttempts()
        );
    }

    @Test
    void shouldMonitorMultipleServices() {

        register("payment-1");

        register("payment-2");

        register("payment-3");

        assertTrue(scheduler.runCycle());

        assertEquals(3, probeCalls.get());

        assertEquals(3, scheduler.getProcessedServices());
    }

    @Test
    void shouldRecoverMultipleUnhealthyServices() {

        register("payment-1");

        register("payment-2");

        healthy.set(false);

        assertTrue(scheduler.runCycle());

        assertEquals(2, recoveryCalls.get());

        assertEquals(2, scheduler.getDetectedFailures());
    }

    @Test
    void shouldRespectRecoveryCooldownAcrossCycles() {

        register("payment-1");

        healthy.set(false);

        for (int i = 0; i < 10; i++) {

            assertTrue(scheduler.runCycle());
        }

        assertEquals(1, recoveryCalls.get());

        assertEquals(10, scheduler.getDetectedFailures());

        assertEquals(
                9,
                coordinator.getStatistics("payment-1")
                        .cooldownRejections()
        );
    }

    @Test
    void shouldSkipIsolatedService() {

        ServiceInstance service =
                register("payment-1");

        service.setStatus(ServiceStatus.ISOLATED);

        healthy.set(false);

        assertTrue(scheduler.runCycle());

        assertEquals(0, probeCalls.get());

        assertEquals(0, recoveryCalls.get());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldNotMonitorDeregisteredService() {

        register("payment-1");

        registry.deregister("payment-1");

        assertTrue(scheduler.runCycle());

        assertEquals(0, probeCalls.get());
    }

    @Test
    void shouldMonitorNewlyRegisteredServices() {

        scheduler.runCycle();

        register("payment-1");

        scheduler.runCycle();

        assertEquals(1, probeCalls.get());

        assertEquals(2, scheduler.getCompletedCycles());
    }

    @Test
    void shouldContinueMonitoringAfterRecoveryException() {

        register("payment-1");

        register("payment-2");

        healthy.set(false);

        engine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    if (event.getServiceId()
                            .equals("payment-1")) {

                        throw new IllegalStateException(
                                "Controlled recovery exception"
                        );
                    }

                    recoveryCalls.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Recovered"
                    );
                }
        );

        assertTrue(scheduler.runCycle());

        assertEquals(1, scheduler.getProcessingErrors());

        assertEquals(1, recoveryCalls.get());

        assertEquals(2, scheduler.getProcessedServices());
    }

    @Test
    void shouldStartBackgroundMonitoring() throws Exception {

        register("payment-1");

        healthy.set(false);

        CountDownLatch recovered =
                new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    recoveryCalls.incrementAndGet();

                    recovered.countDown();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Automatically recovered"
                    );
                }
        );

        assertTrue(scheduler.start());

        assertTrue(scheduler.isRunning());

        assertTrue(
                recovered.await(5, TimeUnit.SECONDS)
        );

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldExecuteRepeatedBackgroundCycles()
            throws Exception {

        register("payment-1");

        CountDownLatch observations =
                new CountDownLatch(3);

        AutomatedFailureDetector localDetector =
                new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(registry, 15000),
                        new ActiveHealthChecker(
                                registry,
                                service -> {

                                    observations.countDown();

                                    return true;
                                }
                        )
                );

        try (MonitoringScheduler localScheduler =
                     new MonitoringScheduler(
                             registry,
                             localDetector,
                             coordinator,
                             Duration.ofMillis(20)
                     )) {

            localScheduler.start();

            assertTrue(
                    observations.await(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            localScheduler.close();

            assertTrue(
                    localScheduler.awaitTermination(
                            Duration.ofSeconds(5)
                    )
            );

            assertTrue(
                    localScheduler.getCompletedCycles() >= 2
            );
        }
    }

    @Test
    void shouldPreventDuplicateSchedulerStart() {

        assertTrue(scheduler.start());

        assertFalse(scheduler.start());
    }

    @Test
    void shouldPreventOverlappingMonitoringCycles()
            throws Exception {

        register("payment-1");

        CountDownLatch entered =
                new CountDownLatch(1);

        CountDownLatch release =
                new CountDownLatch(1);

        AutomatedFailureDetector localDetector =
                new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(registry, 15000),
                        new ActiveHealthChecker(
                                registry,
                                service -> {

                                    entered.countDown();

                                    await(release);

                                    return true;
                                }
                        )
                );

        try (MonitoringScheduler localScheduler =
                     new MonitoringScheduler(
                             registry,
                             localDetector,
                             coordinator,
                             Duration.ofSeconds(1)
                     );

             ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            Future<Boolean> first =
                    executor.submit(localScheduler::runCycle);

            try {

                await(entered);

                assertTrue(
                        localScheduler.isCycleInProgress()
                );

                assertFalse(localScheduler.runCycle());

                assertEquals(
                        1,
                        localScheduler.getSkippedCycles()
                );

            } finally {

                release.countDown();
            }

            assertTrue(
                    first.get(5, TimeUnit.SECONDS)
            );

            assertFalse(
                    localScheduler.isCycleInProgress()
            );
        }
    }

    @Test
    void shouldCloseScheduler() throws Exception {

        scheduler.start();

        scheduler.close();

        assertFalse(scheduler.isRunning());

        assertTrue(scheduler.isClosed());

        assertTrue(
                scheduler.awaitTermination(
                        Duration.ofSeconds(5)
                )
        );
    }

    @Test
    void shouldSupportRepeatedCloseCalls() {

        scheduler.close();

        assertDoesNotThrow(scheduler::close);

        assertTrue(scheduler.isClosed());
    }

    @Test
    void shouldRejectStartAfterClose() {

        scheduler.close();

        assertThrows(
                IllegalStateException.class,
                scheduler::start
        );
    }

    @Test
    void shouldRejectManualCycleAfterClose() {

        register("payment-1");

        scheduler.close();

        assertFalse(scheduler.runCycle());

        assertEquals(0, probeCalls.get());
    }

    @Test
    void shouldPreserveThreadInterruption() {

        register("payment-1");

        try {

            Thread.currentThread().interrupt();

            assertFalse(scheduler.runCycle());

            assertEquals(0, probeCalls.get());

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectInvalidMonitoringIntervals() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringScheduler(
                        registry,
                        detector,
                        coordinator,
                        Duration.ZERO
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringScheduler(
                        registry,
                        detector,
                        coordinator,
                        Duration.ofSeconds(-1)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringScheduler(
                        registry,
                        detector,
                        coordinator,
                        Duration.ofSeconds(Long.MAX_VALUE)
                )
        );
    }

    @Test
    void shouldRejectNullDependencies() {

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringScheduler(
                        null,
                        detector,
                        coordinator,
                        Duration.ofSeconds(1)
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringScheduler(
                        registry,
                        null,
                        coordinator,
                        Duration.ofSeconds(1)
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringScheduler(
                        registry,
                        detector,
                        null,
                        Duration.ofSeconds(1)
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringScheduler(
                        registry,
                        detector,
                        coordinator,
                        null
                )
        );
    }
}
