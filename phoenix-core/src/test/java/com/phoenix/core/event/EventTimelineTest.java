
package com.phoenix.core.event;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EventTimelineTest {

    private final InMemoryEventStore store =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(store);

    private final EventTimeline timeline =
            new EventTimeline(store);

    private final Instant baseTime =
            Instant.parse("2026-12-06T12:00:00Z");

    private PhoenixEvent createEvent(
            PhoenixEventType type,
            EventSeverity severity,
            String serviceId,
            int offsetSeconds,
            Map<String, String> metadata) {

        return new PhoenixEvent(
                UUID.randomUUID(),
                baseTime.plusSeconds(offsetSeconds),
                type,
                severity,
                serviceId,
                type.name(),
                metadata
        );
    }

    @BeforeEach
    void setUp() {

        publisher.publish(
                createEvent(
                        PhoenixEventType.SERVICE_REGISTERED,
                        EventSeverity.INFO,
                        "payment-1",
                        0,
                        Map.of()
                )
        );

        publisher.publish(
                createEvent(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.WARN,
                        "payment-1",
                        1,
                        Map.of()
                )
        );

        publisher.publish(
                createEvent(
                        PhoenixEventType.RECOVERY_STARTED,
                        EventSeverity.INFO,
                        "payment-1",
                        2,
                        Map.of("recoveryId", "recovery-1")
                )
        );

        publisher.publish(
                createEvent(
                        PhoenixEventType.RECOVERY_SUCCEEDED,
                        EventSeverity.INFO,
                        "payment-1",
                        3,
                        Map.of(
                                "recoveryId", "recovery-1",
                                "durationMillis", "250"
                        )
                )
        );

        publisher.publish(
                createEvent(
                        PhoenixEventType.RETRY_SCHEDULED,
                        EventSeverity.DEBUG,
                        "inventory-1",
                        4,
                        Map.of("executionId", "execution-1")
                )
        );

        publisher.publish(
                createEvent(
                        PhoenixEventType.RETRY_EXHAUSTED,
                        EventSeverity.ERROR,
                        "inventory-1",
                        5,
                        Map.of("executionId", "execution-1")
                )
        );
    }

    @Test
    void shouldReturnAllEvents() {

        assertEquals(6, timeline.getAllEvents().size());

        assertEquals(6, timeline.size());
    }

    @Test
    void shouldReturnServiceTimeline() {

        List<PhoenixEvent> events =
                timeline.getServiceTimeline("payment-1");

        assertEquals(4, events.size());

        assertTrue(
                events.stream()
                        .allMatch(event ->
                                event.serviceId()
                                        .equals("payment-1")
                        )
        );
    }

    @Test
    void shouldReturnEmptyTimelineForUnknownService() {

        assertTrue(
                timeline.getServiceTimeline("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldFilterByEventType() {

        List<PhoenixEvent> events =
                timeline.getEventsByType(
                        PhoenixEventType.RECOVERY_SUCCEEDED
                );

        assertEquals(1, events.size());

        assertEquals(
                "payment-1",
                events.getFirst().serviceId()
        );
    }

    @Test
    void shouldFilterBySeverity() {

        List<PhoenixEvent> events =
                timeline.getEventsBySeverity(
                        EventSeverity.ERROR
                );

        assertEquals(1, events.size());

        assertEquals(
                PhoenixEventType.RETRY_EXHAUSTED,
                events.getFirst().type()
        );
    }

    @Test
    void shouldReturnCorrelatedRecoveryEvents() {

        List<PhoenixEventType> types =
                timeline.getRecoveryTimeline("recovery-1")
                        .stream()
                        .map(PhoenixEvent::type)
                        .toList();

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                types
        );
    }

    @Test
    void shouldReturnCorrelatedRetryEvents() {

        List<PhoenixEventType> types =
                timeline.getRetryTimeline("execution-1")
                        .stream()
                        .map(PhoenixEvent::type)
                        .toList();

        assertEquals(
                List.of(
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_EXHAUSTED
                ),
                types
        );
    }

    @Test
    void shouldReturnEventsWithinTimeRange() {

        List<PhoenixEvent> events =
                timeline.query(
                        EventQuery.builder()
                                .from(baseTime.plusSeconds(1))
                                .to(baseTime.plusSeconds(3))
                                .build()
                );

        assertEquals(3, events.size());
    }

    @Test
    void shouldSupportCombinedFiltering() {

        List<PhoenixEvent> events =
                timeline.query(
                        EventQuery.builder()
                                .serviceId("payment-1")
                                .severity(EventSeverity.INFO)
                                .build()
                );

        assertEquals(3, events.size());
    }

    @Test
    void shouldRespectQueryLimit() {

        List<PhoenixEvent> events =
                timeline.query(
                        EventQuery.builder()
                                .serviceId("payment-1")
                                .limit(2)
                                .build()
                );

        assertEquals(2, events.size());

        assertEquals(
                PhoenixEventType.SERVICE_REGISTERED,
                events.getFirst().type()
        );
    }

    @Test
    void shouldReturnLatestEvents() {

        List<PhoenixEventType> types =
                timeline.getLatestEvents(2)
                        .stream()
                        .map(PhoenixEvent::type)
                        .toList();

        assertEquals(
                List.of(
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_EXHAUSTED
                ),
                types
        );
    }

    @Test
    void shouldHandleLatestLimitLargerThanStore() {

        assertEquals(
                6,
                timeline.getLatestEvents(100).size()
        );
    }

    @Test
    void shouldRejectInvalidLatestLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> timeline.getLatestEvents(0)
        );
    }

    @Test
    void shouldCountMatchingEvents() {

        long count = timeline.count(
                EventQuery.builder()
                        .serviceId("payment-1")
                        .build()
        );

        assertEquals(4L, count);
    }

    @Test
    void shouldCountAllMatchesRegardlessOfQueryLimit() {

        long count = timeline.count(
                EventQuery.builder()
                        .serviceId("payment-1")
                        .limit(1)
                        .build()
        );

        assertEquals(4L, count);
    }

    @Test
    void shouldReturnImmutableQueryResults() {

        List<PhoenixEvent> events =
                timeline.getServiceTimeline("payment-1");

        assertThrows(
                UnsupportedOperationException.class,
                events::clear
        );

        assertEquals(6, store.size());
    }

    @Test
    void shouldPreserveSnapshotAfterNewPublication() {

        List<PhoenixEvent> snapshot =
                timeline.getAllEvents();

        publisher.publish(
                createEvent(
                        PhoenixEventType.SERVICE_REGISTERED,
                        EventSeverity.INFO,
                        "new-service",
                        6,
                        Map.of()
                )
        );

        assertEquals(6, snapshot.size());

        assertEquals(7, timeline.size());
    }

    @Test
    void shouldExposeEvictedEventCount() {

        InMemoryEventStore boundedStore =
                new InMemoryEventStore(2);

        EventTimeline boundedTimeline =
                new EventTimeline(boundedStore);

        for (PhoenixEvent event : store.snapshot()) {

            boundedStore.append(event);
        }

        assertEquals(2, boundedTimeline.size());

        assertEquals(
                4L,
                boundedTimeline.getEvictedEventCount()
        );
    }

    @Test
    void shouldPreserveInsertionOrder() {

        publisher.publish(
                createEvent(
                        PhoenixEventType.HEARTBEAT_RECEIVED,
                        EventSeverity.DEBUG,
                        "payment-1",
                        -10,
                        Map.of()
                )
        );

        assertEquals(
                PhoenixEventType.HEARTBEAT_RECEIVED,
                timeline.getAllEvents().getLast().type()
        );
    }

    @Test
    void shouldHandleEmptyStore() {

        store.clear();

        assertTrue(timeline.getAllEvents().isEmpty());

        assertTrue(timeline.getLatestEvents(5).isEmpty());

        assertEquals(
                0L,
                timeline.count(
                        EventQuery.builder().build()
                )
        );
    }

    @Test
    void shouldRejectNullStore() {

        assertThrows(
                NullPointerException.class,
                () -> new EventTimeline(null)
        );
    }

    @Test
    void shouldRejectNullQuery() {

        assertThrows(
                NullPointerException.class,
                () -> timeline.query(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> timeline.count(null)
        );
    }
}
