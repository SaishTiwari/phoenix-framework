
package com.phoenix.core.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class EventQueryTest {

    private final Instant timestamp =
            Instant.parse("2026-12-06T12:00:00Z");

    private final PhoenixEvent event =
            new PhoenixEvent(
                    UUID.randomUUID(),
                    timestamp,
                    PhoenixEventType.RECOVERY_SUCCEEDED,
                    EventSeverity.INFO,
                    "payment-1",
                    "Recovery completed",
                    Map.of(
                            "recoveryId", "recovery-123",
                            "failureType", "CRASH",
                            "durationMillis", "250"
                    )
            );

    @Test
    void shouldMatchUnrestrictedQuery() {

        assertTrue(
                EventQuery.builder()
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldMatchServiceId() {

        assertTrue(
                EventQuery.builder()
                        .serviceId("payment-1")
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectDifferentServiceId() {

        assertFalse(
                EventQuery.builder()
                        .serviceId("inventory-1")
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldMatchEventType() {

        assertTrue(
                EventQuery.builder()
                        .eventType(
                                PhoenixEventType.RECOVERY_SUCCEEDED
                        )
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectDifferentEventType() {

        assertFalse(
                EventQuery.builder()
                        .eventType(
                                PhoenixEventType.RECOVERY_FAILED
                        )
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldMatchSeverity() {

        assertTrue(
                EventQuery.builder()
                        .severity(EventSeverity.INFO)
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectDifferentSeverity() {

        assertFalse(
                EventQuery.builder()
                        .severity(EventSeverity.ERROR)
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldMatchInclusiveTimeRange() {

        assertTrue(
                EventQuery.builder()
                        .from(timestamp)
                        .to(timestamp)
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectEventBeforeStartTime() {

        assertFalse(
                EventQuery.builder()
                        .from(timestamp.plusSeconds(1))
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectEventAfterEndTime() {

        assertFalse(
                EventQuery.builder()
                        .to(timestamp.minusSeconds(1))
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldMatchRecoveryId() {

        assertTrue(
                EventQuery.builder()
                        .recoveryId("recovery-123")
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectMissingMetadata() {

        assertFalse(
                EventQuery.builder()
                        .executionId("execution-123")
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldRejectDifferentMetadataValue() {

        assertFalse(
                EventQuery.builder()
                        .metadata("failureType", "NETWORK")
                        .build()
                        .matches(event)
        );
    }

    @Test
    void shouldCombineMultipleCriteria() {

        EventQuery query = EventQuery.builder()
                .serviceId("payment-1")
                .eventType(
                        PhoenixEventType.RECOVERY_SUCCEEDED
                )
                .severity(EventSeverity.INFO)
                .metadata("failureType", "CRASH")
                .recoveryId("recovery-123")
                .from(timestamp.minusSeconds(10))
                .to(timestamp.plusSeconds(10))
                .build();

        assertTrue(query.matches(event));
    }

    @Test
    void shouldRejectWhenAnyCriterionDoesNotMatch() {

        EventQuery query = EventQuery.builder()
                .serviceId("payment-1")
                .severity(EventSeverity.ERROR)
                .recoveryId("recovery-123")
                .build();

        assertFalse(query.matches(event));
    }

    @Test
    void shouldPreserveQueryAfterBuilderChanges() {

        EventQuery.Builder builder =
                EventQuery.builder()
                        .metadata("failureType", "CRASH");

        EventQuery first = builder.build();

        builder.metadata("failureType", "NETWORK");

        EventQuery second = builder.build();

        assertTrue(first.matches(event));

        assertFalse(second.matches(event));
    }

    @Test
    void shouldPreserveConfiguredLimit() {

        assertEquals(
                10,
                EventQuery.builder()
                        .limit(10)
                        .build()
                        .getLimit()
        );
    }

    @Test
    void shouldRejectInvalidLimit() {

        assertThrows(
                IllegalArgumentException.class,
                () -> EventQuery.builder().limit(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> EventQuery.builder().limit(-1)
        );
    }

    @Test
    void shouldRejectInvalidTimeRange() {

        assertThrows(
                IllegalArgumentException.class,
                () -> EventQuery.builder()
                        .from(timestamp.plusSeconds(1))
                        .to(timestamp)
                        .build()
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> EventQuery.builder().serviceId(" ")
        );
    }

    @Test
    void shouldRejectBlankMetadataKey() {

        assertThrows(
                IllegalArgumentException.class,
                () -> EventQuery.builder().metadata(" ", "value")
        );
    }

    @Test
    void shouldRejectNullCriteria() {

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().serviceId(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().eventType(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().severity(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().from(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().to(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().metadata(null, "value")
        );

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder().metadata("key", null)
        );
    }

    @Test
    void shouldRejectNullEvent() {

        assertThrows(
                NullPointerException.class,
                () -> EventQuery.builder()
                        .build()
                        .matches(null)
        );
    }
}
