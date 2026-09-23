package com.phoenix.core.registry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServiceRegistryTest {

    @Test
    void shouldRegisterFindAndDeregisterService() {

        // Arrange
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        // Act - Register service
        registry.register(service);

        // Assert - Service was registered
        assertEquals(1, registry.size());

        ServiceInstance registeredService =
                registry.findById("payment-1");

        assertNotNull(registeredService);
        assertEquals("payment-service", registeredService.getServiceName());
        assertEquals(ServiceStatus.UNKNOWN, registeredService.getStatus());

        // Act - Deregister service
        ServiceInstance removedService =
                registry.deregister("payment-1");

        // Assert - Service was removed
        assertNotNull(removedService);
        assertEquals("payment-1", removedService.getServiceId());
        assertEquals(0, registry.size());
        assertNull(registry.findById("payment-1"));
    }

    @Test
    void shouldRegisterMultipleServices() {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance paymentService = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        ServiceInstance orderService = new ServiceInstance(
                "order-1",
                "order-service",
                "localhost",
                8082
        );

        registry.register(paymentService);
        registry.register(orderService);

        assertEquals(2, registry.size());
        assertNotNull(registry.findById("payment-1"));
        assertNotNull(registry.findById("order-1"));
    }
}