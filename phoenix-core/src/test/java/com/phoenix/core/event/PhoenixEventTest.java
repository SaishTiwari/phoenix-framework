
package com.phoenix.core.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PhoenixEventTest {

    private PhoenixEvent createEvent() {

        return PhoenixEvent.create(
                PhoenixEventType.FAILURE_DETECTED,
                EventSeverity.ERROR,
                "payment-1",
                "Payment service unavailable"
        );
    }

    @Test
    void shouldCreateValidEvent() {

        PhoenixEvent event = createEvent();

        assertNotNull(event.eventId());
        assertNotNull(event.timestamp());

        assertEquals(
                PhoenixEventType.FAILURE_DETECTED,
                event.type()
        );

        assertEquals(
                EventSeverity.ERROR,
                event.severity()
        );

        assertEquals("payment-1", event.serviceId());

        assertEquals(
                "Payment service unavailable",
                event.message()
        );

        assertTrue(event.metadata().isEmpty());
    }

    @Test
    void shouldGenerateUniqueEventIds() {

        PhoenixEvent first = createEvent();
        PhoenixEvent second = createEvent();

        assertNotEquals(
                first.eventId(),
                second.eventId()
        );
    }

    @Test
    void shouldGenerateCurrentTimestamp() {

        Instant before = Instant.now();

        PhoenixEvent event = createEvent();

        Instant after = Instant.now();

        assertFalse(
                event.timestamp().isBefore(before)
        );

        assertFalse(
                event.timestamp().isAfter(after)
        );
    }

    @Test
    void shouldSupportExplicitEventIdentityAndTimestamp() {

        UUID eventId = UUID.randomUUID();

        Instant timestamp =
                Instant.parse("2026-12-06T12:00:00Z");

        PhoenixEvent event = new PhoenixEvent(
                eventId,
                timestamp,
                PhoenixEventType.FRAMEWORK_STARTED,
                EventSeverity.INFO,
                "phoenix-framework",
                "Framework started",
                Map.of()
        );

        assertEquals(eventId, event.eventId());
        assertEquals(timestamp, event.timestamp());
    }

    @Test
    void shouldSupportStructuredMetadata() {

        PhoenixEvent event = PhoenixEvent.create(
                PhoenixEventType.RECOVERY_SUCCEEDED,
                EventSeverity.INFO,
                "payment-1",
                "Recovery completed",
                Map.of(
                        "strategy", "RESTART",
                        "durationMs", "420"
                )
        );

        assertEquals(
                "RESTART",
                event.metadata().get("strategy")
        );

        assertEquals(
                "420",
                event.metadata().get("durationMs")
        );
    }

    @Test
    void shouldDefensivelyCopyMetadata() {

        Map<String, String> metadata =
                new HashMap<>();

        metadata.put("strategy", "RESTART");

        PhoenixEvent event = PhoenixEvent.create(
                PhoenixEventType.RECOVERY_STARTED,
                EventSeverity.INFO,
                "payment-1",
                "Recovery started",
                metadata
        );

        metadata.put("strategy", "ISOLATE");

        assertEquals(
                "RESTART",
                event.metadata().get("strategy")
        );
    }

    @Test
    void shouldPreventMetadataModification() {

        PhoenixEvent event = createEvent();

        assertThrows(
                UnsupportedOperationException.class,
                () -> event.metadata().put(
                        "strategy",
                        "RESTART"
                )
        );
    }

    @Test
    void shouldRejectNullEventId() {

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixEvent(
                        null,
                        Instant.now(),
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "Failure detected",
                        Map.of()
                )
        );
    }

    @Test
    void shouldRejectNullTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixEvent(
                        UUID.randomUUID(),
                        null,
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "Failure detected",
                        Map.of()
                )
        );
    }

    @Test
    void shouldRejectNullEventType() {

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        null,
                        EventSeverity.INFO,
                        "payment-1",
                        "Event"
                )
        );
    }

    @Test
    void shouldRejectNullSeverity() {

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        null,
                        "payment-1",
                        "Event"
                )
        );
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        null,
                        "Event"
                )
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "   ",
                        "Event"
                )
        );
    }

    @Test
    void shouldRejectNullMessage() {

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        null
                )
        );
    }

    @Test
    void shouldRejectBlankMessage() {

        assertThrows(
                IllegalArgumentException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "   "
                )
        );
    }

    @Test
    void shouldRejectNullMetadata() {

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "Event",
                        null
                )
        );
    }

    @Test
    void shouldRejectNullMetadataKey() {

        Map<String, String> metadata =
                new HashMap<>();

        metadata.put(null, "value");

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "Event",
                        metadata
                )
        );
    }

    @Test
    void shouldRejectNullMetadataValue() {

        Map<String, String> metadata =
                new HashMap<>();

        metadata.put("strategy", null);

        assertThrows(
                NullPointerException.class,
                () -> PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.ERROR,
                        "payment-1",
                        "Event",
                        metadata
                )
        );
    }
}
