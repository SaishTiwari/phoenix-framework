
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

public final class RecoveryCoordinator {

    private final ServiceRegistry registry;

    private final RecoveryEngine recoveryEngine;

    private final RecoveryTracker recoveryTracker;

    private final Set<String> activeRecoveries =
            ConcurrentHashMap.newKeySet();

    public RecoveryCoordinator(
            ServiceRegistry registry,
            RecoveryEngine recoveryEngine) {

        this(
                registry,
                recoveryEngine,
                new RecoveryTracker(
                        new RecoveryConfiguration(
                                Duration.ZERO
                        )
                )
        );
    }

    public RecoveryCoordinator(
            ServiceRegistry registry,
            RecoveryEngine recoveryEngine,
            RecoveryTracker recoveryTracker) {

        this.registry = Objects.requireNonNull(
                registry,
                "Service registry must not be null"
        );

        this.recoveryEngine = Objects.requireNonNull(
                recoveryEngine,
                "Recovery engine must not be null"
        );

        this.recoveryTracker = Objects.requireNonNull(
                recoveryTracker,
                "Recovery tracker must not be null"
        );
    }

    public RecoveryResult coordinate(
            FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        String serviceId =
                failureEvent.getServiceId();

        if (Thread.currentThread().isInterrupted()) {

            return rejected(
                    serviceId,
                    "Recovery skipped: thread interrupted"
            );
        }

        if (!activeRecoveries.add(serviceId)) {

            recoveryTracker.recordDuplicateRejection(
                    serviceId
            );

            return rejected(
                    serviceId,
                    "Recovery already in progress"
            );
        }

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
        }
    }

    public boolean isRecoveryInProgress(
            String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        return activeRecoveries.contains(serviceId);
    }

    public int getActiveRecoveryCount() {

        return activeRecoveries.size();
    }

    public RecoveryStatistics getStatistics(
            String serviceId) {

        return recoveryTracker.getStatistics(
                serviceId
        );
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
