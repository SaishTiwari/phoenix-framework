
package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ActiveHealthIsolationTest {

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
    void shouldPreserveIsolationWhenServiceIsHealthy() {

        ServiceInstance service = registerService();

        service.setStatus(ServiceStatus.ISOLATED);

        HealthProbe probe = instance -> true;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        assertTrue(checker.checkHealth("payment-1"));

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldPreserveIsolationWhenServiceIsUnhealthy() {

        ServiceInstance service = registerService();

        service.setStatus(ServiceStatus.ISOLATED);

        HealthProbe probe = instance -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        assertFalse(checker.checkHealth("payment-1"));

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldNotModifyStatusDuringReadOnlyProbe() {

        ServiceInstance service = registerService();

        service.setStatus(ServiceStatus.UNHEALTHY);

        HealthProbe probe = instance -> true;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        assertTrue(checker.probeHealth("payment-1"));

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldPreserveIsolationDuringInFlightHealthCheck()
            throws Exception {

        ServiceInstance service = registerService();

        service.setStatus(ServiceStatus.UNHEALTHY);

        CountDownLatch probeStarted =
                new CountDownLatch(1);

        CountDownLatch allowProbeCompletion =
                new CountDownLatch(1);

        HealthProbe probe = instance -> {

            probeStarted.countDown();

            try {

                if (!allowProbeCompletion.await(
                        5,
                        TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timed out waiting to complete probe"
                    );
                }

                return true;

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                return false;
            }
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        try {

            Future<Boolean> healthResult =
                    executor.submit(
                            () -> checker.checkHealth("payment-1")
                    );

            assertTrue(
                    probeStarted.await(5, TimeUnit.SECONDS)
            );

            service.setStatus(ServiceStatus.ISOLATED);

            allowProbeCompletion.countDown();

            assertTrue(
                    healthResult.get(5, TimeUnit.SECONDS)
            );

            assertEquals(
                    ServiceStatus.ISOLATED,
                    service.getStatus()
            );

        } finally {

            allowProbeCompletion.countDown();

            executor.shutdownNow();
        }
    }
}
