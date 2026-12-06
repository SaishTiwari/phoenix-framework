
package com.phoenix.core.monitoring.health;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Map;
import java.util.Objects;

public class ActiveHealthChecker {

    private final ServiceRegistry serviceRegistry;

    private final HealthProbe healthProbe;

    private final EventPublisher eventPublisher;

    public ActiveHealthChecker(
            ServiceRegistry serviceRegistry,
            HealthProbe healthProbe) {

        this(
                serviceRegistry,
                healthProbe,
                EventPublisher.noOp()
        );
    }

    public ActiveHealthChecker(
            ServiceRegistry serviceRegistry,
            HealthProbe healthProbe,
            EventPublisher eventPublisher) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );

        this.healthProbe = Objects.requireNonNull(
                healthProbe,
                "Health probe must not be null"
        );

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    public boolean probeHealth(String serviceId) {

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return false;
        }

        boolean healthy = healthProbe.isHealthy(service);

        publishHealthEvent(service, healthy, "PROBE");

        return healthy;
    }

    public boolean checkHealth(String serviceId) {

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return false;
        }

        boolean healthy = healthProbe.isHealthy(service);

        service.updateHealthStatus(
                healthy
                        ? ServiceStatus.HEALTHY
                        : ServiceStatus.UNHEALTHY
        );

        publishHealthEvent(service, healthy, "CHECK");

        return healthy;
    }

    private void publishHealthEvent(
            ServiceInstance service,
            boolean healthy,
            String operation) {

        eventPublisher.publish(
                PhoenixEvent.create(
                        healthy
                                ? PhoenixEventType.HEALTH_CHECK_SUCCEEDED
                                : PhoenixEventType.HEALTH_CHECK_FAILED,

                        healthy
                                ? EventSeverity.DEBUG
                                : EventSeverity.WARN,

                        service.getServiceId(),

                        healthy
                                ? "Service health probe succeeded"
                                : "Service health probe failed",

                        Map.of(
                                "operation", operation,
                                "status", service.getStatus().name(),
                                "healthy", String.valueOf(healthy)
                        )
                )
        );
    }
}
