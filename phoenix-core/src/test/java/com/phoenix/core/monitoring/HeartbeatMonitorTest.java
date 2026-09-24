package com.phoenix.core.monitoring;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HeartbeatMonitorTest {

    @Test
    void shouldRecordHeartbeatForRegisteredService() {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        HeartbeatMonitor monitor = new HeartbeatMonitor(registry, 10_000);
        assertEquals(ServiceStatus.UNKNOWN, service.getStatus());
        assertEquals(0, service.getLastHeartbeat());

        boolean recorded = monitor.recordHeartbeat("payment-1");

        assertTrue(recorded);
        assertTrue(service.getLastHeartbeat() > 0);
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
    }

    @Test
    void shouldRejectHeartbeatFromUnregisteredService() {

        ServiceRegistry registry = new ServiceRegistry();
        HeartbeatMonitor monitor = new HeartbeatMonitor(registry, 10_000);

        boolean recorded = monitor.recordHeartbeat("unknown-service");

        assertFalse(recorded);
        assertEquals(0, registry.size());
    }

    @Test
    void shouldDetectHeartbeatTimeout() throws InterruptedException {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 50);

        monitor.recordHeartbeat("payment-1");

        assertFalse(monitor.hasTimedOut("payment-1"));

        Thread.sleep(100);

        assertTrue(monitor.hasTimedOut("payment-1"));
    }

    @Test
    void shouldMarkServiceUnhealthyAfterHeartbeatTimeout()
            throws InterruptedException {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "order-1",
                "order-service",
                "localhost",
                8082
        );

        registry.register(service);

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 50);

        monitor.recordHeartbeat("order-1");

        assertEquals(ServiceStatus.HEALTHY, service.getStatus());

        Thread.sleep(100);

        boolean healthy =
                monitor.checkServiceHealth("order-1");

        assertFalse(healthy);
        assertEquals(ServiceStatus.UNHEALTHY, service.getStatus());
    }


}