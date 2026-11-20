package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActiveHealthCheckerTest {

    @Test
    void shouldMarkServiceHealthyWhenProbeSucceeds() {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        HealthProbe successfulProbe =
                serviceInstance -> true;  //is a temporary test implementation of HealthProbe. Pretend the service responded successfully.

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, successfulProbe);

        boolean healthy = checker.checkHealth("payment-1");

        assertTrue(healthy);
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
    }

    @Test
    void shouldMarkServiceUnhealthyWhenProbeFails() {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "order-1",
                "order-service",
                "localhost",
                8082
        );

        registry.register(service);

        HealthProbe failedProbe =
                serviceInstance -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, failedProbe);

        boolean healthy = checker.checkHealth("order-1");

        assertFalse(healthy);
        assertEquals(ServiceStatus.UNHEALTHY, service.getStatus());
    }


    @Test
    void shouldKeepIsolatedServiceIsolatedWhenProbeIsHealthy() {
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.ISOLATED);
        registry.register(service);

        HealthProbe probe = instance -> true;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        boolean healthy = checker.checkHealth("payment-1");

        assertTrue(healthy);
        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
    }

    @Test
    void shouldKeepIsolatedServiceIsolatedWhenProbeIsUnhealthy() {
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.ISOLATED);
        registry.register(service);

        HealthProbe probe = instance -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        boolean healthy = checker.checkHealth("payment-1");

        assertFalse(healthy);
        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
    }


}
