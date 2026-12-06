
package com.phoenix.core.failure;

import com.phoenix.core.event.CentralizedEventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.InMemoryEventStore;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class FailureDetectionEventIntegrationTest {

    private final InMemoryEventStore eventStore =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(eventStore);

    private final ServiceRegistry registry =
            new ServiceRegistry(publisher);

    private final AtomicBoolean timedOut =
            new AtomicBoolean(false);

    private final HeartbeatMonitor heartbeatMonitor =
            new HeartbeatMonitor(
                    registry,
                    5000,
                    publisher
            ) {

                @Override
                public boolean hasTimedOut(String serviceId) {

                    return timedOut.get();
                }
            };

    private final FailureDetector detector =
            new FailureDetector(
                    registry,
                    heartbeatMonitor,
                    publisher
            );

    @BeforeEach
    void setUp() {

        registry.register(
                new ServiceInstance(
                        "payment-1",
                        "payment",
                        "localhost",
                        8081
                )
        );

        eventStore.clear();
    }

    @Test
    void shouldPublishFailureDetectionEvent() {

        timedOut.set(true);

        FailureEvent failure =
                detector.detectHeartbeatFailure("payment-1");

        assertNotNull(failure);

        PhoenixEvent event =
                eventStore.snapshot().getFirst();

        assertEquals(
                PhoenixEventType.FAILURE_DETECTED,
                event.type()
        );

        assertEquals(
                EventSeverity.WARN,
                event.severity()
        );

        assertEquals("payment-1", event.serviceId());

        assertEquals(
                "HEARTBEAT_TIMEOUT",
                event.metadata().get("evidence")
        );
    }

    @Test
    void shouldPublishFailureClassificationEvent() {

        timedOut.set(true);

        FailureEvent failure =
                detector.detectHeartbeatFailure("payment-1");

        assertNotNull(failure);

        assertEquals(
                FailureType.TIMEOUT,
                failure.getFailureType()
        );

        PhoenixEvent event =
                eventStore.snapshot().getLast();

        assertEquals(
                PhoenixEventType.FAILURE_CLASSIFIED,
                event.type()
        );

        assertEquals(
                EventSeverity.INFO,
                event.severity()
        );

        assertEquals(
                "TIMEOUT",
                event.metadata().get("failureType")
        );

        assertEquals(
                "HEARTBEAT_TIMEOUT",
                event.metadata().get("evidence")
        );
    }

    @Test
    void shouldPublishEventsInCorrectOrder() {

        timedOut.set(true);

        detector.detectHeartbeatFailure("payment-1");

        List<PhoenixEvent> events =
                eventStore.snapshot();

        assertEquals(2, events.size());

        assertEquals(
                PhoenixEventType.FAILURE_DETECTED,
                events.get(0).type()
        );

        assertEquals(
                PhoenixEventType.FAILURE_CLASSIFIED,
                events.get(1).type()
        );
    }

    @Test
    void shouldNotPublishFailureForHealthyHeartbeat() {

        timedOut.set(false);

        assertNull(
                detector.detectHeartbeatFailure("payment-1")
        );

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldNotPublishFailureForUnknownService() {

        timedOut.set(true);

        assertNull(
                detector.detectHeartbeatFailure("unknown")
        );

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldPreserveFailureReason() {

        timedOut.set(true);

        FailureEvent failure =
                detector.detectHeartbeatFailure("payment-1");

        assertNotNull(failure);

        for (PhoenixEvent event : eventStore.snapshot()) {

            assertEquals(
                    "Heartbeat timeout exceeded",
                    event.metadata().get("reason")
            );
        }
    }

    @Test
    void shouldContinueDetectionAfterListenerFailure() {

        timedOut.set(true);

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Diagnostic listener failed"
            );
        });

        FailureEvent failure = assertDoesNotThrow(
                () -> detector.detectHeartbeatFailure(
                        "payment-1"
                )
        );

        assertNotNull(failure);

        assertEquals(2, eventStore.size());

        assertEquals(
                2L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldPreserveOriginalConstructor() {

        timedOut.set(true);

        FailureDetector originalDetector =
                new FailureDetector(
                        registry,
                        heartbeatMonitor
                );

        assertNotNull(
                originalDetector.detectHeartbeatFailure(
                        "payment-1"
                )
        );

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldRejectNullPublisher() {

        assertThrows(
                NullPointerException.class,
                () -> new FailureDetector(
                        registry,
                        heartbeatMonitor,
                        null
                )
        );
    }

    @Test
    void shouldShareEventTimelineAcrossComponents() {

        eventStore.clear();

        registry.register(
                new ServiceInstance(
                        "inventory-1",
                        "inventory",
                        "localhost",
                        8082
                )
        );

        heartbeatMonitor.recordHeartbeat("inventory-1");

        timedOut.set(true);

        detector.detectHeartbeatFailure("inventory-1");

        registry.deregister("inventory-1");

        List<PhoenixEventType> eventTypes =
                eventStore.snapshot()
                        .stream()
                        .map(PhoenixEvent::type)
                        .toList();

        assertEquals(
                List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.HEARTBEAT_RECEIVED,
                        PhoenixEventType.FAILURE_DETECTED,
                        PhoenixEventType.FAILURE_CLASSIFIED,
                        PhoenixEventType.SERVICE_DEREGISTERED
                ),
                eventTypes
        );

        assertTrue(
                eventStore.snapshot()
                        .stream()
                        .allMatch(event ->
                                event.serviceId()
                                        .equals("inventory-1")
                        )
        );
    }
}
