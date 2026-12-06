
package com.phoenix.core.recovery;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Map;
import java.util.Objects;

public class RestartRecoveryStrategy implements RecoveryStrategy {

    private final ServiceRegistry serviceRegistry;

    private final ServiceRestarter serviceRestarter;

    private final HealthVerificationRunner verificationRunner;

    private final EventPublisher eventPublisher;

    public RestartRecoveryStrategy(
            ServiceRegistry serviceRegistry,
            ServiceRestarter serviceRestarter,
            HealthVerificationRunner verificationRunner) {

        this(
                serviceRegistry,
                serviceRestarter,
                verificationRunner,
                EventPublisher.noOp()
        );
    }

    public RestartRecoveryStrategy(
            ServiceRegistry serviceRegistry,
            ServiceRestarter serviceRestarter,
            HealthVerificationRunner verificationRunner,
            EventPublisher eventPublisher) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );

        this.serviceRestarter = Objects.requireNonNull(
                serviceRestarter,
                "Service restarter must not be null"
        );

        this.verificationRunner = Objects.requireNonNull(
                verificationRunner,
                "Verification runner must not be null"
        );

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    @Override
    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        String serviceId = failureEvent.getServiceId();

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Service not found in registry"
            );
        }

        boolean restartAccepted =
                serviceRestarter.restart(service);

        if (!restartAccepted) {

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Service restart request failed"
            );
        }

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.SERVICE_RESTARTED,
                        EventSeverity.INFO,
                        serviceId,
                        "Service restart request accepted",
                        Map.of(
                                "strategy", "RESTART",
                                "restartAccepted", "true",
                                "healthVerified", "false"
                        )
                )
        );

        VerificationResult verificationResult =
                verificationRunner.verifyWithResult(serviceId);

        VerificationStatus status =
                verificationResult.status();

        int attempts =
                verificationResult.attemptsPerformed();

        if (status == VerificationStatus.INTERRUPTED) {

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Restart verification interrupted after "
                            + attempts + " health checks"
            );
        }

        if (status == VerificationStatus.TIMED_OUT) {

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Restart verification timed out after "
                            + attempts + " health checks"
            );
        }

        if (status == VerificationStatus.ATTEMPTS_EXHAUSTED) {

            service.updateHealthStatus(
                    ServiceStatus.UNHEALTHY
            );

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.PENDING_VERIFICATION,
                    "Restart health verification exhausted after "
                            + attempts + " attempts"
            );
        }

        if (status == VerificationStatus.VERIFIED) {

            boolean statusUpdated =
                    service.updateHealthStatus(
                            ServiceStatus.HEALTHY
                    );

            if (!statusUpdated) {

                return new RecoveryResult(
                        serviceId,
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Service is healthy but remains isolated pending reintegration"
                );
            }

            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.SUCCEEDED,
                    "Service restart verified by health checks"
            );
        }

        throw new IllegalStateException(
                "Unsupported verification status: " + status
        );
    }
}
