
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Objects;

public class RestartRecoveryStrategy implements RecoveryStrategy {

    private final ServiceRegistry serviceRegistry;
    private final ServiceRestarter serviceRestarter;
    private final HealthVerificationRunner verificationRunner;

    public RestartRecoveryStrategy(
            ServiceRegistry serviceRegistry,
            ServiceRestarter serviceRestarter,
            HealthVerificationRunner verificationRunner) {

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
    }

    @Override
    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        String serviceId = failureEvent.getServiceId();
        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Service not found in registry"
            );
        }

        boolean restartAccepted = serviceRestarter.restart(service);

        if (!restartAccepted) {
            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.FAILED,
                    "Service restart request failed"
            );
        }

        boolean healthy = verificationRunner.verify(serviceId);

        if (!healthy) {
            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.PENDING_VERIFICATION,
                    "Restart accepted; service health not verified after retry attempts"
            );
        }

        if (service.getStatus() == ServiceStatus.ISOLATED) {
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
}
