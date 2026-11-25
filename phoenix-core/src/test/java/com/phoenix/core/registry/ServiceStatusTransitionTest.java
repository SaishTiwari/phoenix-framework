
package com.phoenix.core.registry;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ServiceStatusTransitionTest {

    private final ServiceInstance service = new ServiceInstance(
            "payment-1",
            "payment-service",
            "localhost",
            8081
    );

    @Test
    void shouldUpdateStatusWhenExpectedStatusMatches() {
        service.setStatus(ServiceStatus.UNHEALTHY);

        boolean updated = service.compareAndSetStatus(
                ServiceStatus.UNHEALTHY,
                ServiceStatus.HEALTHY
        );

        assertTrue(updated);
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
    }

    @Test
    void shouldRejectUpdateWhenExpectedStatusDoesNotMatch() {
        service.setStatus(ServiceStatus.ISOLATED);

        boolean updated = service.compareAndSetStatus(
                ServiceStatus.UNHEALTHY,
                ServiceStatus.HEALTHY
        );

        assertFalse(updated);
        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
    }

    @Test
    void shouldRejectNullExpectedStatus() {
        assertThrows(
                NullPointerException.class,
                () -> service.compareAndSetStatus(
                        null,
                        ServiceStatus.HEALTHY
                )
        );
    }

    @Test
    void shouldRejectNullNewStatus() {
        assertThrows(
                NullPointerException.class,
                () -> service.compareAndSetStatus(
                        ServiceStatus.UNKNOWN,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullDirectStatusUpdate() {
        assertThrows(
                NullPointerException.class,
                () -> service.setStatus(null)
        );

        assertEquals(ServiceStatus.UNKNOWN, service.getStatus());
    }

    @Test
    void shouldAllowOnlyOneCompetingStatusTransition()
            throws Exception {

        service.setStatus(ServiceStatus.UNHEALTHY);

        CountDownLatch startSignal = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {
            Future<Boolean> recovery = executor.submit(() -> {
                startSignal.await();

                return service.compareAndSetStatus(
                        ServiceStatus.UNHEALTHY,
                        ServiceStatus.HEALTHY
                );
            });

            Future<Boolean> isolation = executor.submit(() -> {
                startSignal.await();

                return service.compareAndSetStatus(
                        ServiceStatus.UNHEALTHY,
                        ServiceStatus.ISOLATED
                );
            });

            startSignal.countDown();

            boolean recoverySucceeded =
                    recovery.get(5, TimeUnit.SECONDS);

            boolean isolationSucceeded =
                    isolation.get(5, TimeUnit.SECONDS);

            assertNotEquals(
                    recoverySucceeded,
                    isolationSucceeded
            );

            ServiceStatus expectedStatus = recoverySucceeded
                    ? ServiceStatus.HEALTHY
                    : ServiceStatus.ISOLATED;

            assertEquals(expectedStatus, service.getStatus());

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldUpdateUnknownServiceToHealthy() {
        assertTrue(
                service.updateHealthStatus(ServiceStatus.HEALTHY)
        );

        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
    }

    @Test
    void shouldUpdateHealthyServiceToUnhealthy() {
        service.setStatus(ServiceStatus.HEALTHY);

        assertTrue(
                service.updateHealthStatus(ServiceStatus.UNHEALTHY)
        );

        assertEquals(ServiceStatus.UNHEALTHY, service.getStatus());
    }

    @Test
    void shouldUpdateUnhealthyServiceToHealthy() {
        service.setStatus(ServiceStatus.UNHEALTHY);

        assertTrue(
                service.updateHealthStatus(ServiceStatus.HEALTHY)
        );

        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
    }

    @Test
    void shouldRejectHealthyUpdateForIsolatedService() {
        service.setStatus(ServiceStatus.ISOLATED);

        assertFalse(
                service.updateHealthStatus(ServiceStatus.HEALTHY)
        );

        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
    }

    @Test
    void shouldRejectUnhealthyUpdateForIsolatedService() {
        service.setStatus(ServiceStatus.ISOLATED);

        assertFalse(
                service.updateHealthStatus(ServiceStatus.UNHEALTHY)
        );

        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
    }

    @Test
    void shouldRejectNullHealthStatus() {
        assertThrows(
                NullPointerException.class,
                () -> service.updateHealthStatus(null)
        );

        assertEquals(ServiceStatus.UNKNOWN, service.getStatus());
    }

    @Test
    void shouldRejectUnsupportedHealthStatuses() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.updateHealthStatus(
                        ServiceStatus.UNKNOWN
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.updateHealthStatus(
                        ServiceStatus.ISOLATED
                )
        );

        assertEquals(ServiceStatus.UNKNOWN, service.getStatus());
    }

    @Test
    void shouldPreserveIsolationDuringConcurrentHealthUpdates()
            throws Exception {

        service.setStatus(ServiceStatus.UNHEALTHY);

        CountDownLatch startSignal = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {
            Future<?> healthUpdates = executor.submit(() -> {
                startSignal.await();

                for (int i = 0; i < 1000; i++) {
                    service.updateHealthStatus(
                            ServiceStatus.HEALTHY
                    );

                    service.updateHealthStatus(
                            ServiceStatus.UNHEALTHY
                    );
                }

                return null;
            });

            Future<?> isolation = executor.submit(() -> {
                startSignal.await();

                service.setStatus(ServiceStatus.ISOLATED);

                return null;
            });

            startSignal.countDown();

            healthUpdates.get(5, TimeUnit.SECONDS);
            isolation.get(5, TimeUnit.SECONDS);

            assertEquals(
                    ServiceStatus.ISOLATED,
                    service.getStatus()
            );

        } finally {
            executor.shutdownNow();
        }
    }
}
