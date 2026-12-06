
package com.phoenix.core.monitoring;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Map;
import java.util.Objects;

public class HeartbeatMonitor {

    private final ServiceRegistry serviceRegistry;

    private final long timeoutMillis;

    private final EventPublisher eventPublisher;

    public HeartbeatMonitor(
            ServiceRegistry serviceRegistry,
            long timeoutMillis) {

        this(
                serviceRegistry,
                timeoutMillis,
                EventPublisher.noOp()
        );
    }

    public HeartbeatMonitor(
            ServiceRegistry serviceRegistry,
            long timeoutMillis,
            EventPublisher eventPublisher) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );

        if (timeoutMillis <= 0) {

            throw new IllegalArgumentException(
                    "Heartbeat timeout must be positive"
            );
        }

        this.timeoutMillis = timeoutMillis;

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    public boolean recordHeartbeat(String serviceId) {

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return false;
        }

        service.updateHeartbeat();

        service.updateHealthStatus(
                ServiceStatus.HEALTHY
        );

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.HEARTBEAT_RECEIVED,
                        EventSeverity.DEBUG,
                        serviceId,
                        "Service heartbeat received",
                        Map.of(
                                "status",
                                service.getStatus().name()
                        )
                )
        );

        return true;
    }

    public boolean hasTimedOut(String serviceId) {

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return false;
        }

        long lastHeartbeat =
                service.getLastHeartbeat();

        if (lastHeartbeat == 0) {

            return false;
        }

        return System.currentTimeMillis()
                - lastHeartbeat > timeoutMillis;
    }

    public boolean checkServiceHealth(String serviceId) {

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            return false;
        }

        if (hasTimedOut(serviceId)) {

            service.updateHealthStatus(
                    ServiceStatus.UNHEALTHY
            );

            eventPublisher.publish(
                    PhoenixEvent.create(
                            PhoenixEventType.HEARTBEAT_TIMEOUT,
                            EventSeverity.WARN,
                            serviceId,
                            "Service heartbeat timeout detected",
                            Map.of(
                                    "timeoutMillis",
                                    String.valueOf(timeoutMillis),
                                    "status",
                                    service.getStatus().name()
                            )
                    )
            );

            return false;
        }

        return service.getStatus()
                == ServiceStatus.HEALTHY;
    }
}
