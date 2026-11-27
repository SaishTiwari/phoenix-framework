
package com.phoenix.core.routing;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class HealthyInstanceSelectorTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final HealthyInstanceSelector selector =
            new HealthyInstanceSelector(registry);

    private ServiceInstance registerService(
            String serviceId,
            String serviceName,
            int port,
            ServiceStatus status) {

        ServiceInstance service = new ServiceInstance(
                serviceId,
                serviceName,
                "localhost",
                port
        );

        service.setStatus(status);

        registry.register(service);

        return service;
    }

    @Test
    void shouldSelectHealthyAlternative() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2", "payment-service",
                8082, ServiceStatus.HEALTHY
        );

        Optional<ServiceInstance> result =
                selector.selectAlternative("payment-1");

        assertTrue(result.isPresent());
        assertSame(alternative, result.get());
    }

    @Test
    void shouldExcludeOriginalServiceInstance() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.HEALTHY
        );

        assertTrue(
                selector.selectAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeUnhealthyInstances() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", "payment-service",
                8082, ServiceStatus.UNHEALTHY
        );

        assertTrue(
                selector.selectAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeIsolatedInstances() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", "payment-service",
                8082, ServiceStatus.ISOLATED
        );

        assertTrue(
                selector.selectAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeInstancesWithUnknownStatus() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", "payment-service",
                8082, ServiceStatus.UNKNOWN
        );

        assertTrue(
                selector.selectAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldExcludeUnrelatedServices() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        registerService(
                "order-1", "order-service",
                8082, ServiceStatus.HEALTHY
        );

        assertTrue(
                selector.selectAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyForUnknownServiceId() {

        assertTrue(
                selector.selectAlternative("missing-service")
                        .isEmpty()
        );
    }

    @Test
    void shouldSelectAlternativeDeterministically() {

        registerService(
                "payment-1", "payment-service",
                8081, ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-4", "payment-service",
                8084, ServiceStatus.HEALTHY
        );

        ServiceInstance expected = registerService(
                "payment-2", "payment-service",
                8082, ServiceStatus.HEALTHY
        );

        registerService(
                "payment-3", "payment-service",
                8083, ServiceStatus.HEALTHY
        );

        Optional<ServiceInstance> result =
                selector.selectAlternative("payment-1");

        assertTrue(result.isPresent());
        assertSame(expected, result.get());
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> selector.selectAlternative(null)
        );
    }

    @Test
    void shouldRejectNullRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new HealthyInstanceSelector(null)
        );
    }
}
