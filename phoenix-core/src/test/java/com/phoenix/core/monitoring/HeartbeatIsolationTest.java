
package com.phoenix.core.monitoring;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class HeartbeatIsolationTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private ServiceInstance registerService() {

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        return service;
    }

    @Test
    void shouldPreserveIsolationWhenHeartbeatIsReceived() {

        ServiceInstance service = registerService();

        service.setStatus(ServiceStatus.ISOLATED);

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 5000);

        assertTrue(
                monitor.recordHeartbeat("payment-1")
        );

        assertTrue(service.getLastHeartbeat() > 0);

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldPreserveIsolationWhenHeartbeatTimesOut()
            throws InterruptedException {

        ServiceInstance service = registerService();

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 1);

        assertTrue(
                monitor.recordHeartbeat("payment-1")
        );

        service.setStatus(ServiceStatus.ISOLATED);

        long startTime = System.nanoTime();

        while (!monitor.hasTimedOut("payment-1")) {

            if (System.nanoTime() - startTime
                    >= TimeUnit.SECONDS.toNanos(5)) {

                fail("Heartbeat did not time out");
            }

            Thread.sleep(1);
        }

        assertTrue(
                monitor.hasTimedOut("payment-1")
        );

        assertFalse(
                monitor.checkServiceHealth("payment-1")
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldNotReportIsolatedServiceAsOperationallyHealthy() {

        ServiceInstance service = registerService();

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 5000);

        service.setStatus(ServiceStatus.ISOLATED);

        assertTrue(
                monitor.recordHeartbeat("payment-1")
        );

        assertFalse(
                monitor.checkServiceHealth("payment-1")
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }
}
