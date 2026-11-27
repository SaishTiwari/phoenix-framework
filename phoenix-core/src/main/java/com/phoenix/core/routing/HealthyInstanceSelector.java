
package com.phoenix.core.routing;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

public class HealthyInstanceSelector {

    private final ServiceRegistry serviceRegistry;

    public HealthyInstanceSelector(
            ServiceRegistry serviceRegistry) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );
    }

    public Optional<ServiceInstance> selectAlternative(
            String failedServiceId) {

        Objects.requireNonNull(
                failedServiceId,
                "Failed service ID must not be null"
        );

        ServiceInstance failedService =
                serviceRegistry.findById(failedServiceId);

        if (failedService == null) {
            return Optional.empty();
        }

        return serviceRegistry.getAllServices()
                .stream()
                .filter(service ->
                        !failedServiceId.equals(
                                service.getServiceId()
                        )
                )
                .filter(service ->
                        Objects.equals(
                                failedService.getServiceName(),
                                service.getServiceName()
                        )
                )
                .filter(service ->
                        service.getStatus()
                                == ServiceStatus.HEALTHY
                )
                .min(Comparator.comparing(
                        ServiceInstance::getServiceId
                ));
    }
}
