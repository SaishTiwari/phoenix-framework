
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Objects;

public class IsolationRecoveryStrategy implements RecoveryStrategy {

    private final ServiceRegistry serviceRegistry;

    public IsolationRecoveryStrategy(ServiceRegistry serviceRegistry) {
        this.serviceRegistry = Objects.requireNonNull(serviceRegistry);
    }

    @Override
    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(failureEvent, "Failure event must not be null");

        String serviceId = failureEvent.getServiceId();
        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return new RecoveryResult(
                    serviceId,
                    false,
                    "Service not found in registry"
            );
        }

        if (service.getStatus() == ServiceStatus.ISOLATED) {
            return new RecoveryResult(
                    serviceId,
                    true,
                    "Service is already isolated"
            );
        }

        service.setStatus(ServiceStatus.ISOLATED);

        return new RecoveryResult(
                serviceId,
                true,
                "Service marked as isolated in registry"
        );
    }
}
