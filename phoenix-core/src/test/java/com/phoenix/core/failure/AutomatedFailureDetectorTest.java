
package com.phoenix.core.failure;

import com.phoenix.core.event.*;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AutomatedFailureDetectorTest {

    private ServiceRegistry registry;

    private InMemoryEventStore eventStore;

    private CentralizedEventPublisher publisher;

    private AutomatedFailureDetector detector;

    private AtomicBoolean healthy;

    private AtomicBoolean heartbeatTimedOut;

    private AtomicInteger probeCalls;

    @BeforeEach
    void setUp() {

        eventStore = new InMemoryEventStore(100);

        publisher =
                new CentralizedEventPublisher(eventStore);

        registry = new ServiceRegistry(publisher);

        healthy = new AtomicBoolean(true);

        heartbeatTimedOut = new AtomicBoolean(false);

        probeCalls = new AtomicInteger();

        HeartbeatMonitor heartbeatMonitor =
                new HeartbeatMonitor(registry, 15000) {

                    @Override
                    public boolean hasTimedOut(String serviceId) {

                        return heartbeatTimedOut.get();
                    }
                };

        ActiveHealthChecker healthChecker =
                new ActiveHealthChecker(
                        registry,
                        service -> {

                            probeCalls.incrementAndGet();

                            return healthy.get();
                        },
                        publisher
                );

        detector = new AutomatedFailureDetector(
                registry,
                heartbeatMonitor,
                healthChecker,
                publisher
        );
    }

    private ServiceInstance registerService(
            ServiceStatus status) {

        ServiceInstance service =
                new ServiceInstance(
                        "payment-1",
                        "payment",
                        "localhost",
                        8081
                );

        service.setStatus(status);

        registry.register(service);

        return service;
    }

    private long countEvents(PhoenixEventType type) {

        return eventStore.snapshot()
                .stream()
                .filter(event -> event.type() == type)
                .count();
    }

    @Test
    void shouldNotDetectFailureForHealthyService() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(1, probeCalls.get());
    }

    @Test
    void shouldNotRecoverWhenHeartbeatTimesOutButProbeSucceeds() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        heartbeatTimedOut.set(true);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(
                0,
                countEvents(PhoenixEventType.FAILURE_DETECTED)
        );
    }

    @Test
    void shouldDetectTimeoutWhenBothSignalsIndicateFailure() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        heartbeatTimedOut.set(true);

        healthy.set(false);

        FailureEvent event =
                detector.detect("payment-1")
                        .orElseThrow();

        assertEquals(
                FailureType.TIMEOUT,
                event.getFailureType()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldDetectNetworkFailureWhenActiveProbeFails() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        healthy.set(false);

        FailureEvent event =
                detector.detect("payment-1")
                        .orElseThrow();

        assertEquals(
                FailureType.NETWORK,
                event.getFailureType()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldRestoreHealthyStatusAfterSuccessfulProbe() {

        ServiceInstance service =
                registerService(ServiceStatus.UNHEALTHY);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldUpdateUnknownServiceToHealthy() {

        ServiceInstance service =
                registerService(ServiceStatus.UNKNOWN);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldDetectFailureForUnknownServiceStatus() {

        ServiceInstance service =
                registerService(ServiceStatus.UNKNOWN);

        healthy.set(false);

        assertTrue(
                detector.detect("payment-1").isPresent()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldSkipIsolatedService() {

        ServiceInstance service =
                registerService(ServiceStatus.ISOLATED);

        healthy.set(false);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(0, probeCalls.get());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldSkipUnregisteredService() {

        assertTrue(
                detector.detect("unknown-service").isEmpty()
        );

        assertEquals(0, probeCalls.get());
    }

    @Test
    void shouldSkipDeregisteredService() {

        registerService(ServiceStatus.HEALTHY);

        registry.deregister("payment-1");

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(0, probeCalls.get());
    }

    @Test
    void shouldPublishFailureDetectedEvent() {

        registerService(ServiceStatus.HEALTHY);

        healthy.set(false);

        detector.detect("payment-1");

        assertEquals(
                1,
                countEvents(PhoenixEventType.FAILURE_DETECTED)
        );
    }

    @Test
    void shouldPublishFailureClassifiedEvent() {

        registerService(ServiceStatus.HEALTHY);

        healthy.set(false);

        detector.detect("payment-1");

        PhoenixEvent event =
                eventStore.snapshot()
                        .stream()
                        .filter(item ->
                                item.type()
                                        == PhoenixEventType.FAILURE_CLASSIFIED
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "NETWORK",
                event.metadata().get("failureType")
        );

        assertEquals(
                "CONNECTION_FAILURE",
                event.metadata().get("evidence")
        );
    }

    @Test
    void shouldRecordHeartbeatTimeoutEvidence() {

        registerService(ServiceStatus.HEALTHY);

        heartbeatTimedOut.set(true);

        healthy.set(false);

        detector.detect("payment-1");

        PhoenixEvent event =
                eventStore.snapshot()
                        .stream()
                        .filter(item ->
                                item.type()
                                        == PhoenixEventType.FAILURE_DETECTED
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "true",
                event.metadata().get("heartbeatTimedOut")
        );

        assertEquals(
                "false",
                event.metadata().get("healthProbeSuccessful")
        );
    }

    @Test
    void shouldPreserveIsolationDuringHealthProbe() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> {

                            instance.setStatus(
                                    ServiceStatus.ISOLATED
                            );

                            return false;
                        }
                );

        AutomatedFailureDetector localDetector =
                new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(registry, 15000),
                        checker
                );

        assertTrue(
                localDetector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
    }

    @Test
    void shouldSkipServiceRemovedDuringHealthProbe() {

        registerService(ServiceStatus.HEALTHY);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> {

                            registry.deregister(
                                    instance.getServiceId()
                            );

                            return false;
                        }
                );

        AutomatedFailureDetector localDetector =
                new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(registry, 15000),
                        checker
                );

        assertTrue(
                localDetector.detect("payment-1").isEmpty()
        );
    }

    @Test
    void shouldSkipDetectionWhenThreadIsInterrupted() {

        registerService(ServiceStatus.HEALTHY);

        try {

            Thread.currentThread().interrupt();

            assertTrue(
                    detector.detect("payment-1").isEmpty()
            );

            assertEquals(0, probeCalls.get());

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldSkipFailureWhenProbeInterruptsThread() {

        ServiceInstance service =
                registerService(ServiceStatus.HEALTHY);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> {

                            Thread.currentThread().interrupt();

                            return false;
                        }
                );

        AutomatedFailureDetector localDetector =
                new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(registry, 15000),
                        checker
                );

        try {

            assertTrue(
                    localDetector.detect("payment-1").isEmpty()
            );

            assertEquals(
                    ServiceStatus.HEALTHY,
                    service.getStatus()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> detector.detect(null)
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> detector.detect(" ")
        );
    }

    @Test
    void shouldRejectNullDependencies() {

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 15000);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        service -> true
                );

        assertThrows(
                NullPointerException.class,
                () -> new AutomatedFailureDetector(
                        null,
                        monitor,
                        checker
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new AutomatedFailureDetector(
                        registry,
                        null,
                        checker
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new AutomatedFailureDetector(
                        registry,
                        monitor,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new AutomatedFailureDetector(
                        registry,
                        monitor,
                        checker,
                        null
                )
        );
    }
}
