
package com.phoenix.core.event;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public record PhoenixEvent(

        UUID eventId,

        Instant timestamp,

        PhoenixEventType type,

        EventSeverity severity,

        String serviceId,

        String message,

        Map<String, String> metadata

) {

    public PhoenixEvent {

        Objects.requireNonNull(
                eventId,
                "Event ID must not be null"
        );

        Objects.requireNonNull(
                timestamp,
                "Timestamp must not be null"
        );

        Objects.requireNonNull(
                type,
                "Event type must not be null"
        );

        Objects.requireNonNull(
                severity,
                "Event severity must not be null"
        );

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        Objects.requireNonNull(
                message,
                "Message must not be null"
        );

        Objects.requireNonNull(
                metadata,
                "Metadata must not be null"
        );

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        if (message.isBlank()) {

            throw new IllegalArgumentException(
                    "Message must not be blank"
            );
        }

        metadata = Map.copyOf(metadata);
    }

    public static PhoenixEvent create(
            PhoenixEventType type,
            EventSeverity severity,
            String serviceId,
            String message,
            Map<String, String> metadata) {

        return new PhoenixEvent(
                UUID.randomUUID(),
                Instant.now(),
                type,
                severity,
                serviceId,
                message,
                metadata
        );
    }

    public static PhoenixEvent create(
            PhoenixEventType type,
            EventSeverity severity,
            String serviceId,
            String message) {

        return create(
                type,
                severity,
                serviceId,
                message,
                Map.of()
        );
    }
}
