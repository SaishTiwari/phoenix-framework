
package com.phoenix.core.event;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class CentralizedEventPublisherTest {

    private final InMemoryEventStore store =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(store);

    private PhoenixEvent createEvent() {

        return PhoenixEvent.create(
                PhoenixEventType.FAILURE_DETECTED,
                EventSeverity.ERROR,
                "payment-1",
                "Payment service unavailable"
        );
    }

    @Test
    void shouldPublishEventToStore() {

        PhoenixEvent event = createEvent();

        publisher.publish(event);

        assertEquals(
                List.of(event),
                store.snapshot()
        );
    }

    @Test
    void shouldPublishWithoutListeners() {

        assertDoesNotThrow(
                () -> publisher.publish(createEvent())
        );

        assertEquals(1, store.size());
        assertEquals(0, publisher.getListenerCount());
    }

    @Test
    void shouldNotifySubscribedListener() {

        List<PhoenixEvent> received =
                new ArrayList<>();

        publisher.subscribe(received::add);

        PhoenixEvent event = createEvent();

        publisher.publish(event);

        assertEquals(
                List.of(event),
                received
        );
    }

    @Test
    void shouldNotifyMultipleListeners() {

        List<PhoenixEvent> first =
                new ArrayList<>();

        List<PhoenixEvent> second =
                new ArrayList<>();

        publisher.subscribe(first::add);
        publisher.subscribe(second::add);

        PhoenixEvent event = createEvent();

        publisher.publish(event);

        assertEquals(List.of(event), first);
        assertEquals(List.of(event), second);

        assertEquals(2, publisher.getListenerCount());
    }

    @Test
    void shouldStoreEventBeforeNotifyingListeners() {

        PhoenixEvent event = createEvent();

        publisher.subscribe(received -> {

            assertEquals(
                    List.of(received),
                    store.snapshot()
            );
        });

        publisher.publish(event);
    }

    @Test
    void shouldRejectDuplicateSubscription() {

        EventListener listener = event -> {};

        assertTrue(publisher.subscribe(listener));

        assertFalse(publisher.subscribe(listener));

        assertEquals(1, publisher.getListenerCount());
    }

    @Test
    void shouldUnsubscribeListener() {

        AtomicInteger notifications =
                new AtomicInteger();

        EventListener listener =
                event -> notifications.incrementAndGet();

        publisher.subscribe(listener);

        publisher.publish(createEvent());

        assertTrue(
                publisher.unsubscribe(listener)
        );

        publisher.publish(createEvent());

        assertEquals(1, notifications.get());

        assertEquals(0, publisher.getListenerCount());

        assertEquals(2, store.size());
    }

    @Test
    void shouldReturnFalseForUnknownListener() {

        EventListener listener = event -> {};

        assertFalse(
                publisher.unsubscribe(listener)
        );
    }

    @Test
    void shouldIsolateListenerRuntimeExceptions() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Listener failure"
            );
        });

        assertDoesNotThrow(
                () -> publisher.publish(createEvent())
        );

        assertEquals(1, store.size());

        assertEquals(
                1L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldContinueNotifyingAfterListenerFailure() {

        AtomicInteger notifications =
                new AtomicInteger();

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Listener failure"
            );
        });

        publisher.subscribe(
                event -> notifications.incrementAndGet()
        );

        publisher.publish(createEvent());

        assertEquals(1, notifications.get());

        assertEquals(
                1L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldCountMultipleListenerFailures() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "First listener failure"
            );
        });

        publisher.subscribe(event -> {

            throw new IllegalArgumentException(
                    "Second listener failure"
            );
        });

        publisher.publish(createEvent());
        publisher.publish(createEvent());

        assertEquals(
                4L,
                publisher.getListenerFailureCount()
        );

        assertEquals(2, store.size());
    }

    @Test
    void shouldAllowListenerToUnsubscribeItself() {

        AtomicInteger notifications =
                new AtomicInteger();

        EventListener listener = new EventListener() {

            @Override
            public void onEvent(PhoenixEvent event) {

                notifications.incrementAndGet();

                publisher.unsubscribe(this);
            }
        };

        publisher.subscribe(listener);

        publisher.publish(createEvent());
        publisher.publish(createEvent());

        assertEquals(1, notifications.get());

        assertEquals(0, publisher.getListenerCount());
    }

    @Test
    void shouldRespectEventStoreCapacity() {

        InMemoryEventStore boundedStore =
                new InMemoryEventStore(2);

        CentralizedEventPublisher boundedPublisher =
                new CentralizedEventPublisher(boundedStore);

        PhoenixEvent first = createEvent();
        PhoenixEvent second = createEvent();
        PhoenixEvent third = createEvent();

        boundedPublisher.publish(first);
        boundedPublisher.publish(second);
        boundedPublisher.publish(third);

        assertEquals(
                List.of(second, third),
                boundedStore.snapshot()
        );

        assertEquals(
                1L,
                boundedStore.getEvictedEventCount()
        );
    }

    @Test
    void shouldSupportNoOpPublisher() {

        EventPublisher noOpPublisher =
                EventPublisher.noOp();

        assertDoesNotThrow(
                () -> noOpPublisher.publish(createEvent())
        );
    }

    @Test
    void shouldRejectNullEventStore() {

        assertThrows(
                NullPointerException.class,
                () -> new CentralizedEventPublisher(null)
        );
    }

    @Test
    void shouldRejectNullEvent() {

        assertThrows(
                NullPointerException.class,
                () -> publisher.publish(null)
        );

        assertEquals(0, store.size());
    }

    @Test
    void shouldRejectNullSubscription() {

        assertThrows(
                NullPointerException.class,
                () -> publisher.subscribe(null)
        );
    }

    @Test
    void shouldRejectNullUnsubscription() {

        assertThrows(
                NullPointerException.class,
                () -> publisher.unsubscribe(null)
        );
    }

    @Test
    @Timeout(20)
    void shouldSupportConcurrentPublishing()
            throws Exception {

        int workers = 4;
        int eventsPerWorker = 250;
        int totalEvents = workers * eventsPerWorker;

        InMemoryEventStore concurrentStore =
                new InMemoryEventStore(totalEvents);

        CentralizedEventPublisher concurrentPublisher =
                new CentralizedEventPublisher(concurrentStore);

        AtomicInteger notifications =
                new AtomicInteger();

        concurrentPublisher.subscribe(
                event -> notifications.incrementAndGet()
        );

        concurrentPublisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Listener failure"
            );
        });

        ExecutorService executor =
                Executors.newFixedThreadPool(workers);

        CountDownLatch start = new CountDownLatch(1);

        List<Future<?>> futures = new ArrayList<>();

        try {

            for (int worker = 0; worker < workers; worker++) {

                futures.add(executor.submit(() -> {

                    if (!start.await(5, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                                "Start signal timed out"
                        );
                    }

                    for (int i = 0; i < eventsPerWorker; i++) {

                        concurrentPublisher.publish(
                                createEvent()
                        );
                    }

                    return null;
                }));
            }

            start.countDown();

            for (Future<?> future : futures) {

                future.get(10, TimeUnit.SECONDS);
            }

            assertEquals(
                    totalEvents,
                    concurrentStore.size()
            );

            assertEquals(
                    totalEvents,
                    notifications.get()
            );

            assertEquals(
                    (long) totalEvents,
                    concurrentPublisher.getListenerFailureCount()
            );

            assertEquals(
                    0L,
                    concurrentStore.getEvictedEventCount()
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }
}
