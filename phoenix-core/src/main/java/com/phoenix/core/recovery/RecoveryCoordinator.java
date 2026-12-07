
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class RecoveryCoordinator {

    private final ServiceRegistry registry;
    private final RecoveryEngine recoveryEngine;
    private final RecoveryTracker recoveryTracker;

    private final Predicate<FailureEvent> suppressionPolicy;

    private final AtomicLong suppressedRecoveries =
            new AtomicLong();

    private final Set<String> activeRecoveries =
            ConcurrentHashMap.newKeySet();

    private final Set<String> activeOperations =
            ConcurrentHashMap.newKeySet();

    public RecoveryCoordinator(
            ServiceRegistry registry,
            RecoveryEngine recoveryEngine) {

        this(
                registry,
                recoveryEngine,
                new RecoveryTracker(
                        new RecoveryConfiguration(Duration.ZERO)
                )
        );
    }

    public RecoveryCoordinator(
            ServiceRegistry registry,
            RecoveryEngine recoveryEngine,
            RecoveryTracker recoveryTracker) {

        this(
                registry,
                recoveryEngine,
                recoveryTracker,
                failureEvent -> false
        );
    }

    public RecoveryCoordinator(
            ServiceRegistry registry,
            RecoveryEngine recoveryEngine,
            RecoveryTracker recoveryTracker,
            Predicate<FailureEvent> suppressionPolicy) {

        this.registry =
                Objects.requireNonNull(registry);

        this.recoveryEngine =
                Objects.requireNonNull(recoveryEngine);

        this.recoveryTracker =
                Objects.requireNonNull(recoveryTracker);

        this.suppressionPolicy =
                Objects.requireNonNull(suppressionPolicy);
    }

    public RecoveryResult coordinate(
            FailureEvent failureEvent) {

        Objects.requireNonNull(failureEvent);

        String serviceId = failureEvent.getServiceId();

        if (Thread.currentThread().isInterrupted()) {

            return rejected(
                    serviceId,
                    "Recovery skipped: thread interrupted"
            );
        }

        if (!activeOperations.add(serviceId)) {

            recoveryTracker.recordDuplicateRejection(
                    serviceId
            );

            return rejected(
                    serviceId,
                    "Recovery already in progress or lifecycle operation active"
            );
        }

        activeRecoveries.add(serviceId);

        try {

            ServiceInstance service =
                    registry.findById(serviceId);

            if (service == null) {

                return rejected(
                        serviceId,
                        "Cannot recover an unregistered service"
                );
            }

            if (service.getStatus()
                    == ServiceStatus.ISOLATED) {

                return rejected(
                        serviceId,
                        "Recovery skipped: service is isolated"
                );
            }

            if (Thread.currentThread().isInterrupted()) {

                return rejected(
                        serviceId,
                        "Recovery skipped: thread interrupted"
                );
            }

            if (suppressionPolicy.test(failureEvent)) {

                suppressedRecoveries.incrementAndGet();

                return rejected(
                        serviceId,
                        "Recovery suppressed: existing alternative route is valid"
                );
            }

            if (recoveryTracker.isInCooldown(serviceId)) {

                recoveryTracker.recordCooldownRejection(
                        serviceId
                );

                return rejected(
                        serviceId,
                        "Recovery cooldown is active"
                );
            }

            RecoveryResult result;

            try {

                result = recoveryEngine.recover(
                        failureEvent
                );

            } catch (RuntimeException exception) {

                recoveryTracker.recordOutcome(
                        serviceId,
                        RecoveryStatus.FAILED
                );

                throw exception;
            }

            recoveryTracker.recordOutcome(
                    serviceId,
                    result.status()
            );

            return result;

        } finally {

            activeRecoveries.remove(serviceId);

            activeOperations.remove(serviceId);
        }
    }

    public boolean executeLifecycleOperation(
            String serviceId,
            BooleanSupplier operation) {

        Objects.requireNonNull(serviceId);
        Objects.requireNonNull(operation);

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        if (Thread.currentThread().isInterrupted()) {

            return false;
        }

        if (!activeOperations.add(serviceId)) {

            return false;
        }

        try {

            return operation.getAsBoolean();

        } finally {

            activeOperations.remove(serviceId);
        }
    }

    public boolean isOperationInProgress(
            String serviceId) {

        return activeOperations.contains(
                Objects.requireNonNull(serviceId)
        );
    }

    public boolean isRecoveryInProgress(
            String serviceId) {

        return activeRecoveries.contains(
                Objects.requireNonNull(serviceId)
        );
    }

    public int getActiveRecoveryCount() {

        return activeRecoveries.size();
    }

    public long getSuppressedRecoveryCount() {

        return suppressedRecoveries.get();
    }

    public RecoveryStatistics getStatistics(
            String serviceId) {

        return recoveryTracker.getStatistics(serviceId);
    }

    public RecoveryTracker getRecoveryTracker() {

        return recoveryTracker;
    }

    private RecoveryResult rejected(
            String serviceId,
            String reason) {

        return new RecoveryResult(
                serviceId,
                RecoveryStatus.FAILED,
                reason
        );
    }
}
