
package com.phoenix.demo;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public record DemoTopology(
        List<DemoServiceDefinition> services) {

    public DemoTopology {

        Objects.requireNonNull(services);

        services = List.copyOf(services);

        if (services.isEmpty()) {

            throw new IllegalArgumentException(
                    "Topology must contain at least one service"
            );
        }

        Set<String> serviceIds = new HashSet<>();
        Set<Integer> ports = new HashSet<>();

        for (DemoServiceDefinition service : services) {

            if (!serviceIds.add(service.serviceId())) {

                throw new IllegalArgumentException(
                        "Duplicate service ID: "
                                + service.serviceId()
                );
            }

            if (!ports.add(service.port())) {

                throw new IllegalArgumentException(
                        "Duplicate service port: "
                                + service.port()
                );
            }
        }
    }

    public static DemoTopology standard() {

        return new DemoTopology(
                List.of(
                        new DemoServiceDefinition(
                                "payment-1",
                                "payment",
                                9001
                        ),
                        new DemoServiceDefinition(
                                "payment-2",
                                "payment",
                                9002
                        ),
                        new DemoServiceDefinition(
                                "inventory-1",
                                "inventory",
                                9003
                        ),
                        new DemoServiceDefinition(
                                "order-1",
                                "order",
                                9004
                        )
                )
        );
    }

    public Optional<DemoServiceDefinition> findById(
            String serviceId) {

        Objects.requireNonNull(serviceId);

        return services.stream()
                .filter(service ->
                        service.serviceId()
                                .equals(serviceId))
                .findFirst();
    }

    public List<DemoServiceDefinition> findByName(
            String serviceName) {

        Objects.requireNonNull(serviceName);

        return services.stream()
                .filter(service ->
                        service.serviceName()
                                .equals(serviceName))
                .toList();
    }

    public int size() {

        return services.size();
    }
}
