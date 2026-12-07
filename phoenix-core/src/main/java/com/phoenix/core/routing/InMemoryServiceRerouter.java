
package com.phoenix.core.routing;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class InMemoryServiceRerouter
        implements ServiceRerouter {

    private final ServiceRegistry serviceRegistry;

    private final ConcurrentMap<String, String> routingTable =
            new ConcurrentHashMap<>();

    public InMemoryServiceRerouter(
            ServiceRegistry serviceRegistry) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );
    }

    @Override
    public boolean reroute(
            String failedServiceId,
            ServiceInstance alternativeService) {

        Objects.requireNonNull(
                failedServiceId,
                "Failed service ID must not be null"
        );

        Objects.requireNonNull(
                alternativeService,
                "Alternative service must not be null"
        );

        ServiceInstance failedService =
                serviceRegistry.findById(failedServiceId);

        if (failedService == null) {
            return false;
        }

        String alternativeServiceId =
                alternativeService.getServiceId();

        if (failedServiceId.equals(alternativeServiceId)) {
            return false;
        }

        ServiceInstance registeredAlternative =
                serviceRegistry.findById(alternativeServiceId);

        if (registeredAlternative != alternativeService) {
            return false;
        }

        if (!Objects.equals(
                failedService.getServiceName(),
                registeredAlternative.getServiceName())) {

            return false;
        }

        if (registeredAlternative.getStatus()
                != ServiceStatus.HEALTHY) {

            return false;
        }

        routingTable.put(
                failedServiceId,
                alternativeServiceId
        );

        return true;
    }

    public Optional<ServiceInstance> resolveAlternative(
            String failedServiceId) {

        Objects.requireNonNull(
                failedServiceId,
                "Failed service ID must not be null"
        );

        String alternativeServiceId =
                routingTable.get(failedServiceId);

        if (alternativeServiceId == null) {
            return Optional.empty();
        }

        ServiceInstance failedService =
                serviceRegistry.findById(failedServiceId);

        ServiceInstance alternative =
                serviceRegistry.findById(alternativeServiceId);

        if (failedService == null
                || failedService.getStatus()
                == ServiceStatus.HEALTHY
                || alternative == null
                || alternative.getStatus()
                != ServiceStatus.HEALTHY
                || !Objects.equals(
                failedService.getServiceName(),
                alternative.getServiceName())) {

            routingTable.remove(
                    failedServiceId,
                    alternativeServiceId
            );

            return Optional.empty();
        }

        return Optional.of(alternative);
    }

    public boolean clearRoute(String failedServiceId) {

        Objects.requireNonNull(
                failedServiceId,
                "Failed service ID must not be null"
        );

        return routingTable.remove(failedServiceId) != null;
    }

    public int size() {

        return routingTable.size();
    }
}
