
package com.phoenix.core.registry;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class ServiceRegistry {

    private final Map<String, ServiceInstance> services =
            new ConcurrentHashMap<>();

    private final EventPublisher eventPublisher;

    public ServiceRegistry() {

        this(EventPublisher.noOp());
    }

    public ServiceRegistry(EventPublisher eventPublisher) {

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    public void register(ServiceInstance service) {

        Objects.requireNonNull(
                service,
                "Service must not be null"
        );

        ServiceInstance previous = services.put(
                service.getServiceId(),
                service
        );

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.SERVICE_REGISTERED,
                        EventSeverity.INFO,
                        service.getServiceId(),
                        previous == null
                                ? "Service registered"
                                : "Service registration replaced",
                        Map.of(
                                "serviceName",
                                service.getServiceName(),

                                "host",
                                service.getHost(),

                                "port",
                                String.valueOf(service.getPort()),

                                "replaced",
                                String.valueOf(previous != null)
                        )
                )
        );
    }

    public ServiceInstance findById(String serviceId) {

        return services.get(serviceId);
    }

    public Collection<ServiceInstance> getAllServices() {

        return Collections.unmodifiableCollection(
                services.values()
        );
    }

    public ServiceInstance deregister(String serviceId) {

        ServiceInstance removed = services.remove(serviceId);

        if (removed != null) {

            eventPublisher.publish(
                    PhoenixEvent.create(
                            PhoenixEventType.SERVICE_DEREGISTERED,
                            EventSeverity.INFO,
                            serviceId,
                            "Service deregistered",
                            Map.of(
                                    "serviceName",
                                    removed.getServiceName()
                            )
                    )
            );
        }

        return removed;
    }

    public int size() {

        return services.size();
    }
}
