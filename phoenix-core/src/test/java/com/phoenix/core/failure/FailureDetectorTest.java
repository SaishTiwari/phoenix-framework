package com.phoenix.core.failure;

import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FailureDetectorTest {

    @Test
    void shouldNotDetectFailureWhenHeartbeatIsWithinTimeout() {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        HeartbeatMonitor heartbeatMonitor =
                new HeartbeatMonitor(registry, 10_000);

        heartbeatMonitor.recordHeartbeat("payment-1");

        FailureDetector detector =
                new FailureDetector(registry, heartbeatMonitor);

        FailureEvent event =
                detector.detectHeartbeatFailure("payment-1");

        assertNull(event);
    }


    @Test
    void shouldDetectTimeoutFailureWhenHeartbeatExpires()
            throws InterruptedException {

        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);

        HeartbeatMonitor heartbeatMonitor =
                new HeartbeatMonitor(registry, 50);

        heartbeatMonitor.recordHeartbeat("payment-1");

        FailureDetector detector =
                new FailureDetector(registry, heartbeatMonitor);

        // Allow the configured heartbeat timeout to expire
        Thread.sleep(100);

        FailureEvent event =
                detector.detectHeartbeatFailure("payment-1");

        assertNotNull(event);
        assertEquals("payment-1", event.getServiceId());
        assertEquals(FailureType.TIMEOUT, event.getFailureType());
        assertEquals(
                "Heartbeat timeout exceeded",
                event.getReason()
        );
        assertTrue(event.getTimestamp() > 0);
    }

    @Test
    void shouldNotDetectFailureForUnregisteredService() {

        ServiceRegistry registry = new ServiceRegistry();

        HeartbeatMonitor heartbeatMonitor =
                new HeartbeatMonitor(registry, 1_000);

        FailureDetector detector =
                new FailureDetector(registry, heartbeatMonitor);

        FailureEvent event =
                detector.detectHeartbeatFailure("unknown-service");

        assertNull(event);
    }

}