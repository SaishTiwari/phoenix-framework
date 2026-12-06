
package com.phoenix.core.resilience.circuitbreaker;

public class CircuitBreakerOpenException
        extends RuntimeException {

    private final String serviceId;

    public CircuitBreakerOpenException(String serviceId) {

        super("Circuit breaker rejected request for service: "
                + serviceId);

        this.serviceId = serviceId;
    }

    public String getServiceId() {
        return serviceId;
    }
}
