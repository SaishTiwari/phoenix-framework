
package com.phoenix.core.event;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

public class InMemoryEventStore implements EventStore {

    private final int capacity;

    private final Deque<PhoenixEvent> events =
            new ArrayDeque<>();

    private long evictedEventCount;

    public InMemoryEventStore(int capacity) {

        if (capacity < 1) {

            throw new IllegalArgumentException(
                    "Event store capacity must be at least one"
            );
        }

        this.capacity = capacity;
    }

    @Override
    public synchronized void append(PhoenixEvent event) {

        Objects.requireNonNull(
                event,
                "Event must not be null"
        );

        if (events.size() == capacity) {

            events.removeFirst();

            evictedEventCount++;
        }

        events.addLast(event);
    }

    @Override
    public synchronized List<PhoenixEvent> snapshot() {

        return List.copyOf(events);
    }

    @Override
    public synchronized int size() {

        return events.size();
    }

    @Override
    public synchronized long getEvictedEventCount() {

        return evictedEventCount;
    }

    @Override
    public synchronized void clear() {

        events.clear();
    }

    public int getCapacity() {

        return capacity;
    }
}
