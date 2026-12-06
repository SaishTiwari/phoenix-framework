
package com.phoenix.core.event;

import java.util.List;
import java.util.Objects;

public class EventTimeline {

    private final EventStore eventStore;

    public EventTimeline(EventStore eventStore) {

        this.eventStore = Objects.requireNonNull(
                eventStore,
                "Event store must not be null"
        );
    }

    public List<PhoenixEvent> query(EventQuery query) {

        Objects.requireNonNull(
                query,
                "Event query must not be null"
        );

        return eventStore.snapshot()
                .stream()
                .filter(query::matches)
                .limit(query.getLimit())
                .toList();
    }

    public List<PhoenixEvent> getAllEvents() {

        return eventStore.snapshot();
    }

    public List<PhoenixEvent> getServiceTimeline(
            String serviceId) {

        return query(
                EventQuery.builder()
                        .serviceId(serviceId)
                        .build()
        );
    }

    public List<PhoenixEvent> getEventsByType(
            PhoenixEventType eventType) {

        return query(
                EventQuery.builder()
                        .eventType(eventType)
                        .build()
        );
    }

    public List<PhoenixEvent> getEventsBySeverity(
            EventSeverity severity) {

        return query(
                EventQuery.builder()
                        .severity(severity)
                        .build()
        );
    }

    public List<PhoenixEvent> getRecoveryTimeline(
            String recoveryId) {

        return query(
                EventQuery.builder()
                        .recoveryId(recoveryId)
                        .build()
        );
    }

    public List<PhoenixEvent> getRetryTimeline(
            String executionId) {

        return query(
                EventQuery.builder()
                        .executionId(executionId)
                        .build()
        );
    }

    public List<PhoenixEvent> getLatestEvents(int limit) {

        if (limit < 1) {

            throw new IllegalArgumentException(
                    "Event limit must be positive"
            );
        }

        List<PhoenixEvent> snapshot =
                eventStore.snapshot();

        int start = Math.max(
                0,
                snapshot.size() - limit
        );

        return List.copyOf(
                snapshot.subList(
                        start,
                        snapshot.size()
                )
        );
    }

    public long count(EventQuery query) {

        Objects.requireNonNull(
                query,
                "Event query must not be null"
        );

        return eventStore.snapshot()
                .stream()
                .filter(query::matches)
                .count();
    }

    public int size() {

        return eventStore.size();
    }

    public long getEvictedEventCount() {

        return eventStore.getEvictedEventCount();
    }
}
