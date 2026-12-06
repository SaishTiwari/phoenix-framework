
package com.phoenix.core.event;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

public class CentralizedEventPublisher
        implements EventPublisher {

    private final EventStore eventStore;

    private final CopyOnWriteArrayList<EventListener> listeners =
            new CopyOnWriteArrayList<>();

    private final AtomicLong listenerFailureCount =
            new AtomicLong();

    public CentralizedEventPublisher(EventStore eventStore) {

        this.eventStore = Objects.requireNonNull(
                eventStore,
                "Event store must not be null"
        );
    }

    @Override
    public void publish(PhoenixEvent event) {

        Objects.requireNonNull(
                event,
                "Event must not be null"
        );

        eventStore.append(event);

        for (EventListener listener : listeners) {

            try {

                listener.onEvent(event);

            } catch (RuntimeException exception) {

                listenerFailureCount.incrementAndGet();
            }
        }
    }

    public boolean subscribe(EventListener listener) {

        Objects.requireNonNull(
                listener,
                "Event listener must not be null"
        );

        return listeners.addIfAbsent(listener);
    }

    public boolean unsubscribe(EventListener listener) {

        Objects.requireNonNull(
                listener,
                "Event listener must not be null"
        );

        return listeners.remove(listener);
    }

    public int getListenerCount() {

        return listeners.size();
    }

    public long getListenerFailureCount() {

        return listenerFailureCount.get();
    }
}
