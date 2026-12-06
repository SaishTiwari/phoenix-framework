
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

public class IsolationRecoveryStrategy implements RecoveryStrategy {

    private final ServiceRegistry serviceRegistry;

    private final EventPublisher eventPublisher;

    public IsolationRecoveryStrategy(
            ServiceRegistry serviceRegistry) {

        this(
                serviceRegistry,
                EventPublisher.noOp()
        );
    }

    public IsolationRecoveryStrategy(
            ServiceRegistry serviceRegistry,
            EventPublisher eventPublisher) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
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
                    false,
                    "Service not found in registry"
            );
        }

        ServiceStatus previousStatus;

        while (true) {

            previousStatus = service.getStatus();

            if (previousStatus == ServiceStatus.ISOLATED) {

                return new RecoveryResult(
                        serviceId,
                        true,
                        "Service is already isolated"
                );
            }

            if (service.compareAndSetStatus(
                    previousStatus,
                    ServiceStatus.ISOLATED)) {

                break;
            }
        }

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.SERVICE_ISOLATED,
                        EventSeverity.WARN,
                        serviceId,
                        "Service marked as isolated in registry",
                        Map.of(
                                "strategy", "ISOLATE",
                                "previousStatus",
                                previousStatus.name(),
                                "currentStatus",
                                ServiceStatus.ISOLATED.name()
                        )
                )
        );

        return new RecoveryResult(
                serviceId,
                true,
                "Service marked as isolated in registry"
        );
    }
}
