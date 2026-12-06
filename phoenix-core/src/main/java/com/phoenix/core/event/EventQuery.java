
package com.phoenix.core.event;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class EventQuery {

    private final String serviceId;
    private final PhoenixEventType eventType;
    private final EventSeverity severity;
    private final Instant from;
    private final Instant to;
    private final Map<String, String> metadata;
    private final int limit;

    private EventQuery(Builder builder) {

        this.serviceId = builder.serviceId;
        this.eventType = builder.eventType;
        this.severity = builder.severity;
        this.from = builder.from;
        this.to = builder.to;
        this.metadata = Map.copyOf(builder.metadata);
        this.limit = builder.limit;

        if (from != null && to != null && from.isAfter(to)) {

            throw new IllegalArgumentException(
                    "Start time must not be after end time"
            );
        }
    }

    public static Builder builder() {

        return new Builder();
    }

    public boolean matches(PhoenixEvent event) {

        Objects.requireNonNull(event, "Event must not be null");

        if (serviceId != null
                && !serviceId.equals(event.serviceId())) {

            return false;
        }

        if (eventType != null
                && eventType != event.type()) {

            return false;
        }

        if (severity != null
                && severity != event.severity()) {

            return false;
        }

        if (from != null
                && event.timestamp().isBefore(from)) {

            return false;
        }

        if (to != null
                && event.timestamp().isAfter(to)) {

            return false;
        }

        for (Map.Entry<String, String> entry
                : metadata.entrySet()) {

            if (!entry.getValue().equals(
                    event.metadata().get(entry.getKey()))) {

                return false;
            }
        }

        return true;
    }

    public int getLimit() {

        return limit;
    }

    public static final class Builder {

        private String serviceId;
        private PhoenixEventType eventType;
        private EventSeverity severity;
        private Instant from;
        private Instant to;

        private final Map<String, String> metadata =
                new HashMap<>();

        private int limit = Integer.MAX_VALUE;

        private Builder() {
        }

        public Builder serviceId(String serviceId) {

            Objects.requireNonNull(
                    serviceId,
                    "Service ID must not be null"
            );

            if (serviceId.isBlank()) {

                throw new IllegalArgumentException(
                        "Service ID must not be blank"
                );
            }

            this.serviceId = serviceId;

            return this;
        }

        public Builder eventType(PhoenixEventType eventType) {

            this.eventType = Objects.requireNonNull(
                    eventType,
                    "Event type must not be null"
            );

            return this;
        }

        public Builder severity(EventSeverity severity) {

            this.severity = Objects.requireNonNull(
                    severity,
                    "Severity must not be null"
            );

            return this;
        }

        public Builder from(Instant from) {

            this.from = Objects.requireNonNull(
                    from,
                    "Start time must not be null"
            );

            return this;
        }

        public Builder to(Instant to) {

            this.to = Objects.requireNonNull(
                    to,
                    "End time must not be null"
            );

            return this;
        }

        public Builder metadata(String key, String value) {

            Objects.requireNonNull(
                    key,
                    "Metadata key must not be null"
            );

            Objects.requireNonNull(
                    value,
                    "Metadata value must not be null"
            );

            if (key.isBlank()) {

                throw new IllegalArgumentException(
                        "Metadata key must not be blank"
                );
            }

            metadata.put(key, value);

            return this;
        }

        public Builder recoveryId(String recoveryId) {

            return metadata("recoveryId", recoveryId);
        }

        public Builder executionId(String executionId) {

            return metadata("executionId", executionId);
        }

        public Builder limit(int limit) {

            if (limit < 1) {

                throw new IllegalArgumentException(
                        "Query limit must be positive"
                );
            }

            this.limit = limit;

            return this;
        }

        public EventQuery build() {

            return new EventQuery(this);
        }
    }
}
