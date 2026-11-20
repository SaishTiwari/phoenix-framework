
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Objects;

public class RestartRecoveryStrategy implements RecoveryStrategy {

    private final ServiceRegistry serviceRegistry;
    private final ServiceRestarter serviceRestarter;
    private final ActiveHealthChecker healthChecker;

    public RestartRecoveryStrategy(
            ServiceRegistry serviceRegistry,
            ServiceRestarter serviceRestarter,
            ActiveHealthChecker healthChecker) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );

        this.serviceRestarter = Objects.requireNonNull(
                serviceRestarter,
                "Service restarter must not be null"
        );

        this.healthChecker = Objects.requireNonNull(
                healthChecker,
                "Health checker must not be null"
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

        boolean healthy = healthChecker.checkHealth(serviceId);

        if (!healthy) {
            return new RecoveryResult(
                    serviceId,
                    RecoveryStatus.PENDING_VERIFICATION,
                    "Restart accepted; service health not yet verified"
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
                "Service restart verified by health check"
        );
    }
}
