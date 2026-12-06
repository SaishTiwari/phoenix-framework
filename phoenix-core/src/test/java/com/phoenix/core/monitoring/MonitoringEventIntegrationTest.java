
package com.phoenix.core.monitoring;

import com.phoenix.core.event.CentralizedEventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.InMemoryEventStore;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MonitoringEventIntegrationTest {

    private ServiceRegistry registry;

    private ServiceInstance service;

    private InMemoryEventStore eventStore;

    private CentralizedEventPublisher publisher;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        service = new ServiceInstance(
                "payment-1",
                "payment",
                "localhost",
                8081
        );

        registry.register(service);

        eventStore = new InMemoryEventStore(100);

        publisher = new CentralizedEventPublisher(
                eventStore
        );
    }

    private PhoenixEvent latestEvent() {

        return eventStore.snapshot().getLast();
    }

    @Test
    void shouldPublishHeartbeatReceivedEvent() {

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(
                        registry,
                        5000,
                        publisher
                );

        assertTrue(
                monitor.recordHeartbeat("payment-1")
        );

        assertEquals(1, eventStore.size());

        PhoenixEvent event = latestEvent();

        assertEquals(
                PhoenixEventType.HEARTBEAT_RECEIVED,
                event.type()
        );

        assertEquals(
                EventSeverity.DEBUG,
                event.severity()
        );

        assertEquals("payment-1", event.serviceId());

        assertEquals(
                "HEALTHY",
                event.metadata().get("status")
        );
    }

    @Test
    void shouldNotPublishHeartbeatForUnknownService() {

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(
                        registry,
                        5000,
                        publisher
                );

        assertFalse(
                monitor.recordHeartbeat("unknown")
        );

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldPreserveIsolationWhenLoggingHeartbeat() {

        service.setStatus(ServiceStatus.ISOLATED);

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(
                        registry,
                        5000,
                        publisher
                );

        assertTrue(
                monitor.recordHeartbeat("payment-1")
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(
                "ISOLATED",
                latestEvent().metadata().get("status")
        );
    }

    @Test
    void shouldPublishSuccessfulHealthCheck() {

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        publisher
                );

        assertTrue(checker.checkHealth("payment-1"));

        PhoenixEvent event = latestEvent();

        assertEquals(
                PhoenixEventType.HEALTH_CHECK_SUCCEEDED,
                event.type()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(
                "CHECK",
                event.metadata().get("operation")
        );
    }

    @Test
    void shouldPublishFailedHealthCheck() {

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> false,
                        publisher
                );

        assertFalse(checker.checkHealth("payment-1"));

        PhoenixEvent event = latestEvent();

        assertEquals(
                PhoenixEventType.HEALTH_CHECK_FAILED,
                event.type()
        );

        assertEquals(
                EventSeverity.WARN,
                event.severity()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldPublishProbeWithoutChangingStatus() {

        service.setStatus(ServiceStatus.UNHEALTHY);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        publisher
                );

        assertTrue(checker.probeHealth("payment-1"));

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );

        PhoenixEvent event = latestEvent();

        assertEquals(
                PhoenixEventType.HEALTH_CHECK_SUCCEEDED,
                event.type()
        );

        assertEquals(
                "PROBE",
                event.metadata().get("operation")
        );

        assertEquals(
                "true",
                event.metadata().get("healthy")
        );
    }

    @Test
    void shouldPreserveIsolationDuringHealthCheck() {

        service.setStatus(ServiceStatus.ISOLATED);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        publisher
                );

        assertTrue(checker.checkHealth("payment-1"));

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(
                "ISOLATED",
                latestEvent().metadata().get("status")
        );
    }

    @Test
    void shouldNotPublishHealthCheckForUnknownService() {

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        publisher
                );

        assertFalse(checker.checkHealth("unknown"));

        assertFalse(checker.probeHealth("unknown"));

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldShareCentralizedEventStore() {

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(
                        registry,
                        5000,
                        publisher
                );

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> false,
                        publisher
                );

        monitor.recordHeartbeat("payment-1");

        checker.checkHealth("payment-1");

        assertEquals(2, eventStore.size());

        assertEquals(
                PhoenixEventType.HEARTBEAT_RECEIVED,
                eventStore.snapshot().get(0).type()
        );

        assertEquals(
                PhoenixEventType.HEALTH_CHECK_FAILED,
                eventStore.snapshot().get(1).type()
        );
    }

    @Test
    void shouldContinueMonitoringAfterListenerFailure() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Diagnostic listener failed"
            );
        });

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        publisher
                );

        assertTrue(checker.checkHealth("payment-1"));

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(1, eventStore.size());

        assertEquals(
                1L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldPreserveOriginalConstructors() {

        HeartbeatMonitor monitor =
                new HeartbeatMonitor(registry, 5000);

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> true
                );

        assertTrue(monitor.recordHeartbeat("payment-1"));

        assertTrue(checker.checkHealth("payment-1"));

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldRejectNullEventPublishers() {

        assertThrows(
                NullPointerException.class,
                () -> new HeartbeatMonitor(
                        registry,
                        5000,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new ActiveHealthChecker(
                        registry,
                        instance -> true,
                        null
                )
        );
    }
}
