
package com.phoenix.core.resilience.circuitbreaker;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class CircuitBreakerRegistry {

    private final CircuitBreakerConfiguration defaultConfiguration;

    private final ConcurrentMap<String, CircuitBreaker> breakers =
            new ConcurrentHashMap<>();

    public CircuitBreakerRegistry(
            CircuitBreakerConfiguration defaultConfiguration) {

        this.defaultConfiguration = Objects.requireNonNull(
                defaultConfiguration,
                "Default configuration must not be null"
        );
    }

    public CircuitBreaker getOrCreate(String serviceId) {

        validateServiceId(serviceId);

        return breakers.computeIfAbsent(
                serviceId,
                id -> new CircuitBreaker(defaultConfiguration)
        );
    }

    public boolean register(
            String serviceId,
            CircuitBreakerConfiguration configuration) {

        validateServiceId(serviceId);

        Objects.requireNonNull(
                configuration,
                "Configuration must not be null"
        );

        return breakers.putIfAbsent(
                serviceId,
                new CircuitBreaker(configuration)
        ) == null;
    }

    public Optional<CircuitBreaker> findById(
            String serviceId) {

        validateServiceId(serviceId);

        return Optional.ofNullable(
                breakers.get(serviceId)
        );
    }

    public boolean contains(String serviceId) {

        validateServiceId(serviceId);

        return breakers.containsKey(serviceId);
    }

    public int size() {
        return breakers.size();
    }

    private void validateServiceId(String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }
    }
}
