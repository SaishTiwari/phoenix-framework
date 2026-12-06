
package com.phoenix.core.event;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryEventStoreTest {

    private final InMemoryEventStore store =
            new InMemoryEventStore(3);

    private PhoenixEvent createEvent(String message) {

        return PhoenixEvent.create(
                PhoenixEventType.FAILURE_DETECTED,
                EventSeverity.ERROR,
                "payment-1",
                message
        );
    }

    @Test
    void shouldCreateEmptyEventStore() {

        assertEquals(0, store.size());

        assertTrue(store.snapshot().isEmpty());

        assertEquals(0L, store.getEvictedEventCount());
    }

    @Test
    void shouldExposeConfiguredCapacity() {

        assertEquals(3, store.getCapacity());
    }

    @Test
    void shouldAppendEvent() {

        PhoenixEvent event = createEvent("Event 1");

        store.append(event);

        assertEquals(1, store.size());

        assertEquals(
                List.of(event),
                store.snapshot()
        );
    }

    @Test
    void shouldPreserveInsertionOrder() {

        PhoenixEvent first = createEvent("Event 1");
        PhoenixEvent second = createEvent("Event 2");
        PhoenixEvent third = createEvent("Event 3");

        store.append(first);
        store.append(second);
        store.append(third);

        assertEquals(
                List.of(first, second, third),
                store.snapshot()
        );
    }

    @Test
    void shouldNotEvictBeforeCapacityIsExceeded() {

        store.append(createEvent("Event 1"));
        store.append(createEvent("Event 2"));
        store.append(createEvent("Event 3"));

        assertEquals(3, store.size());

        assertEquals(0L, store.getEvictedEventCount());
    }

    @Test
    void shouldEvictOldestEventWhenFull() {

        PhoenixEvent first = createEvent("Event 1");
        PhoenixEvent second = createEvent("Event 2");
        PhoenixEvent third = createEvent("Event 3");
        PhoenixEvent fourth = createEvent("Event 4");

        store.append(first);
        store.append(second);
        store.append(third);
        store.append(fourth);

        assertEquals(
                List.of(second, third, fourth),
                store.snapshot()
        );

        assertEquals(3, store.size());

        assertEquals(1L, store.getEvictedEventCount());
    }

    @Test
    void shouldTrackMultipleEvictions() {

        for (int i = 0; i < 10; i++) {

            store.append(createEvent("Event " + i));
        }

        assertEquals(3, store.size());

        assertEquals(7L, store.getEvictedEventCount());

        assertEquals(
                "Event 7",
                store.snapshot().getFirst().message()
        );

        assertEquals(
                "Event 9",
                store.snapshot().getLast().message()
        );
    }

    @Test
    void shouldSupportSingleEventCapacity() {

        InMemoryEventStore singleStore =
                new InMemoryEventStore(1);

        PhoenixEvent first = createEvent("Event 1");
        PhoenixEvent second = createEvent("Event 2");

        singleStore.append(first);
        singleStore.append(second);

        assertEquals(
                List.of(second),
                singleStore.snapshot()
        );

        assertEquals(1, singleStore.size());

        assertEquals(
                1L,
                singleStore.getEvictedEventCount()
        );
    }

    @Test
    void shouldReturnImmutableSnapshot() {

        store.append(createEvent("Event 1"));

        List<PhoenixEvent> snapshot =
                store.snapshot();

        assertThrows(
                UnsupportedOperationException.class,
                () -> snapshot.add(createEvent("Event 2"))
        );

        assertThrows(
                UnsupportedOperationException.class,
                snapshot::clear
        );

        assertEquals(1, store.size());
    }

    @Test
    void shouldReturnIndependentSnapshot() {

        PhoenixEvent first = createEvent("Event 1");

        store.append(first);

        List<PhoenixEvent> snapshot =
                store.snapshot();

        store.append(createEvent("Event 2"));
        store.append(createEvent("Event 3"));
        store.append(createEvent("Event 4"));

        assertEquals(
                List.of(first),
                snapshot
        );

        assertEquals(3, store.size());
    }

    @Test
    void shouldClearStoredEvents() {

        store.append(createEvent("Event 1"));
        store.append(createEvent("Event 2"));

        store.clear();

        assertEquals(0, store.size());

        assertTrue(store.snapshot().isEmpty());
    }

    @Test
    void shouldPreserveEvictionCountAfterClear() {

        for (int i = 0; i < 5; i++) {

            store.append(createEvent("Event " + i));
        }

        assertEquals(2L, store.getEvictedEventCount());

        store.clear();

        assertEquals(0, store.size());

        assertEquals(2L, store.getEvictedEventCount());
    }

    @Test
    void shouldAcceptNewEventsAfterClear() {

        store.append(createEvent("Event 1"));

        store.clear();

        PhoenixEvent event = createEvent("Event 2");

        store.append(event);

        assertEquals(
                List.of(event),
                store.snapshot()
        );
    }

    @Test
    void shouldRejectNullEventWithoutEviction() {

        store.append(createEvent("Event 1"));
        store.append(createEvent("Event 2"));
        store.append(createEvent("Event 3"));

        List<PhoenixEvent> before =
                store.snapshot();

        assertThrows(
                NullPointerException.class,
                () -> store.append(null)
        );

        assertEquals(before, store.snapshot());

        assertEquals(0L, store.getEvictedEventCount());
    }

    @Test
    void shouldRejectInvalidCapacity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new InMemoryEventStore(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new InMemoryEventStore(-1)
        );
    }

    @Test
    @Timeout(20)
    void shouldSupportConcurrentAppendsWithoutDataLoss()
            throws Exception {

        int workers = 4;

        int eventsPerWorker = 250;

        int totalEvents = workers * eventsPerWorker;

        InMemoryEventStore concurrentStore =
                new InMemoryEventStore(totalEvents);

        ExecutorService executor =
                Executors.newFixedThreadPool(workers);

        CountDownLatch start = new CountDownLatch(1);

        List<Future<?>> futures = new ArrayList<>();

        try {

            for (int worker = 0; worker < workers; worker++) {

                int workerId = worker;

                futures.add(executor.submit(() -> {

                    if (!start.await(5, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                                "Start signal timed out"
                        );
                    }

                    for (int i = 0; i < eventsPerWorker; i++) {

                        concurrentStore.append(
                                createEvent(workerId + "-" + i)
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
                    new HashSet<>(
                            concurrentStore.snapshot()
                    ).size()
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

    @Test
    @Timeout(20)
    void shouldMaintainCapacityDuringConcurrentAppends()
            throws Exception {

        int workers = 4;

        int eventsPerWorker = 250;

        int capacity = 100;

        InMemoryEventStore concurrentStore =
                new InMemoryEventStore(capacity);

        ExecutorService executor =
                Executors.newFixedThreadPool(workers);

        CountDownLatch start = new CountDownLatch(1);

        List<Future<?>> futures = new ArrayList<>();

        try {

            for (int worker = 0; worker < workers; worker++) {

                int workerId = worker;

                futures.add(executor.submit(() -> {

                    if (!start.await(5, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                                "Start signal timed out"
                        );
                    }

                    for (int i = 0; i < eventsPerWorker; i++) {

                        concurrentStore.append(
                                createEvent(workerId + "-" + i)
                        );

                        assertTrue(
                                concurrentStore.size() <= capacity
                        );

                        assertTrue(
                                concurrentStore.snapshot().size()
                                        <= capacity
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
                    capacity,
                    concurrentStore.size()
            );

            assertEquals(
                    (long) workers * eventsPerWorker - capacity,
                    concurrentStore.getEvictedEventCount()
            );

            assertEquals(
                    capacity,
                    new HashSet<>(
                            concurrentStore.snapshot()
                    ).size()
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
