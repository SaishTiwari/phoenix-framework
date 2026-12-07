
package com.phoenix.core.monitoring;

import com.phoenix.core.failure.AutomatedFailureDetector;
import com.phoenix.core.recovery.RecoveryCoordinator;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class MonitoringScheduler
        implements AutoCloseable {

    private final ServiceRegistry registry;

    private final AutomatedFailureDetector detector;

    private final RecoveryCoordinator coordinator;

    private final long intervalNanos;

    private final ScheduledExecutorService executor;

    private final AtomicBoolean cycleInProgress =
            new AtomicBoolean(false);

    private final AtomicLong completedCycles =
            new AtomicLong();

    private final AtomicLong processedServices =
            new AtomicLong();

    private final AtomicLong detectedFailures =
            new AtomicLong();

    private final AtomicLong processingErrors =
            new AtomicLong();

    private final AtomicLong skippedCycles =
            new AtomicLong();

    private volatile boolean running;

    private volatile boolean closed;

    public MonitoringScheduler(
            ServiceRegistry registry,
            AutomatedFailureDetector detector,
            RecoveryCoordinator coordinator,
            Duration monitoringInterval) {

        this.registry =
                Objects.requireNonNull(registry);

        this.detector =
                Objects.requireNonNull(detector);

        this.coordinator =
                Objects.requireNonNull(coordinator);

        Objects.requireNonNull(monitoringInterval);

        if (monitoringInterval.isZero()
                || monitoringInterval.isNegative()) {

            throw new IllegalArgumentException(
                    "Monitoring interval must be positive"
            );
        }

        try {

            this.intervalNanos =
                    monitoringInterval.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "Monitoring interval exceeds supported range",
                    exception
            );
        }

        this.executor =
                Executors.newSingleThreadScheduledExecutor(
                        runnable -> {

                            Thread thread = new Thread(
                                    runnable,
                                    "phoenix-monitoring"
                            );

                            thread.setDaemon(true);

                            return thread;
                        }
                );
    }

    public synchronized boolean start() {

        if (closed) {

            throw new IllegalStateException(
                    "Monitoring scheduler is closed"
            );
        }

        if (running) {

            return false;
        }

        running = true;

        try {

            executor.scheduleWithFixedDelay(
                    this::runCycle,
                    0,
                    intervalNanos,
                    TimeUnit.NANOSECONDS
            );

            return true;

        } catch (RuntimeException exception) {

            running = false;

            throw exception;
        }
    }

    public boolean runCycle() {

        if (closed
                || Thread.currentThread().isInterrupted()) {

            return false;
        }

        if (!cycleInProgress.compareAndSet(false, true)) {

            skippedCycles.incrementAndGet();

            return false;
        }

        try {

            if (closed) {

                return false;
            }

            List<ServiceInstance> services =
                    List.copyOf(registry.getAllServices());

            for (ServiceInstance service : services) {

                if (closed
                        || Thread.currentThread().isInterrupted()) {

                    return false;
                }

                try {

                    processService(service);

                } catch (RuntimeException exception) {

                    processingErrors.incrementAndGet();
                }
            }

            if (closed
                    || Thread.currentThread().isInterrupted()) {

                return false;
            }

            completedCycles.incrementAndGet();

            return true;

        } finally {

            cycleInProgress.set(false);
        }
    }

    private void processService(ServiceInstance service) {

        String serviceId = service.getServiceId();

        if (registry.findById(serviceId) != service) {

            return;
        }

        if (coordinator.isRecoveryInProgress(serviceId)) {

            return;
        }

        processedServices.incrementAndGet();

        detector.detect(serviceId)
                .ifPresent(failureEvent -> {

                    detectedFailures.incrementAndGet();

                    if (!closed
                            && !Thread.currentThread()
                            .isInterrupted()
                            && registry.findById(serviceId)
                            == service) {

                        coordinator.coordinate(failureEvent);
                    }
                });
    }

    public boolean isRunning() {

        return running && !executor.isShutdown();
    }

    public boolean isClosed() {

        return closed;
    }

    public boolean isCycleInProgress() {

        return cycleInProgress.get();
    }

    public long getCompletedCycles() {

        return completedCycles.get();
    }

    public long getProcessedServices() {

        return processedServices.get();
    }

    public long getDetectedFailures() {

        return detectedFailures.get();
    }

    public long getProcessingErrors() {

        return processingErrors.get();
    }

    public long getSkippedCycles() {

        return skippedCycles.get();
    }

    public boolean awaitTermination(Duration timeout)
            throws InterruptedException {

        Objects.requireNonNull(timeout);

        if (timeout.isNegative()) {

            throw new IllegalArgumentException(
                    "Termination timeout must not be negative"
            );
        }

        return executor.awaitTermination(
                timeout.toNanos(),
                TimeUnit.NANOSECONDS
        );
    }

    @Override
    public synchronized void close() {

        if (closed) {

            return;
        }

        closed = true;

        running = false;

        executor.shutdownNow();
    }
}
