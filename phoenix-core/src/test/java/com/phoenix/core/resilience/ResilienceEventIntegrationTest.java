
package com.phoenix.core.resilience;

import com.phoenix.core.event.CentralizedEventPublisher;
import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.InMemoryEventStore;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreaker;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerRegistry;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;
import com.phoenix.core.resilience.retry.RetryExecutor;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ResilienceEventIntegrationTest {

    private final InMemoryEventStore store =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(store);

    private final AtomicLong clock =
            new AtomicLong();

    private final CircuitBreakerConfiguration configuration =
            new CircuitBreakerConfiguration(
                    3,
                    Duration.ofSeconds(10)
            );

    private final CircuitBreaker breaker =
            new CircuitBreaker(
                    configuration,
                    clock::get,
                    "payment-1",
                    publisher
            );

    private RetryExecutor createRetryExecutor(
            int maxAttempts) {

        return new RetryExecutor(
                new ExponentialBackoffPolicy(
                        maxAttempts,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        2
                ),
                duration -> {},
                publisher
        );
    }

    private List<PhoenixEventType> eventTypes() {

        return store.snapshot()
                .stream()
                .map(PhoenixEvent::type)
                .toList();
    }

    private PhoenixEvent lastEvent() {

        return store.snapshot().getLast();
    }

    private void openCircuit() {

        for (int i = 0; i < 3; i++) {

            breaker.recordFailure(
                    breaker.tryAcquirePermission()
                            .orElseThrow()
            );
        }
    }

    private void expireCooldown() {

        clock.addAndGet(
                Duration.ofSeconds(10).toNanos()
        );
    }

    @Test
    void shouldPublishCircuitOpenedEvent() {

        openCircuit();

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED
                ),
                eventTypes()
        );

        assertEquals(
                "CLOSED",
                lastEvent().metadata().get("previousState")
        );

        assertEquals(
                "OPEN",
                lastEvent().metadata().get("currentState")
        );

        assertEquals(
                "3",
                lastEvent().metadata().get("consecutiveFailures")
        );

        assertEquals(
                "payment-1",
                lastEvent().serviceId()
        );
    }

    @Test
    void shouldNotPublishTransitionBeforeThreshold() {

        breaker.recordFailure(
                breaker.tryAcquirePermission()
                        .orElseThrow()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );

        assertTrue(store.snapshot().isEmpty());
    }

    @Test
    void shouldPublishOpenCircuitRejection() {

        openCircuit();

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        assertEquals(
                PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED,
                lastEvent().type()
        );

        assertEquals(
                "COOLDOWN_ACTIVE",
                lastEvent().metadata().get("reason")
        );
    }

    @Test
    void shouldPublishHalfOpenTransition() {

        openCircuit();

        expireCooldown();

        CircuitBreaker.Permission permission =
                breaker.tryAcquirePermission()
                        .orElseThrow();

        assertEquals(
                PhoenixEventType.CIRCUIT_BREAKER_HALF_OPENED,
                lastEvent().type()
        );

        assertEquals(
                "HALF_OPEN",
                lastEvent().metadata().get("currentState")
        );

        breaker.releasePermission(permission);
    }

    @Test
    void shouldPublishConcurrentTrialRejection() {

        openCircuit();

        expireCooldown();

        CircuitBreaker.Permission permission =
                breaker.tryAcquirePermission()
                        .orElseThrow();

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        assertEquals(
                PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED,
                lastEvent().type()
        );

        assertEquals(
                "TRIAL_IN_PROGRESS",
                lastEvent().metadata().get("reason")
        );

        breaker.releasePermission(permission);
    }

    @Test
    void shouldPublishSuccessfulCircuitRecovery() {

        openCircuit();

        expireCooldown();

        breaker.recordSuccess(
                breaker.tryAcquirePermission()
                        .orElseThrow()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                        PhoenixEventType.CIRCUIT_BREAKER_HALF_OPENED,
                        PhoenixEventType.CIRCUIT_BREAKER_CLOSED
                ),
                eventTypes()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );
    }

    @Test
    void shouldPublishFailedRecoveryTrial() {

        openCircuit();

        expireCooldown();

        breaker.recordFailure(
                breaker.tryAcquirePermission()
                        .orElseThrow()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                        PhoenixEventType.CIRCUIT_BREAKER_HALF_OPENED,
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED
                ),
                eventTypes()
        );

        assertEquals(
                "HALF_OPEN",
                lastEvent().metadata().get("previousState")
        );
    }

    @Test
    void shouldRecordTransitionGenerations() {

        openCircuit();

        expireCooldown();

        breaker.recordSuccess(
                breaker.tryAcquirePermission()
                        .orElseThrow()
        );

        List<String> generations =
                store.snapshot()
                        .stream()
                        .map(event ->
                                event.metadata().get("generation")
                        )
                        .toList();

        assertEquals(
                List.of("1", "2", "3"),
                generations
        );
    }

    @Test
    @Timeout(10)
    void shouldPublishOutsideCircuitBreakerLock() {

        AtomicInteger notifications =
                new AtomicInteger();

        publisher.subscribe(event -> {

            assertFalse(
                    Thread.holdsLock(breaker)
            );

            notifications.incrementAndGet();
        });

        openCircuit();

        expireCooldown();

        breaker.recordSuccess(
                breaker.tryAcquirePermission()
                        .orElseThrow()
        );

        assertEquals(3, notifications.get());
    }

    @Test
    void shouldPreserveCircuitStateWhenPublisherFails() {

        EventPublisher failingPublisher = event -> {

            throw new IllegalStateException(
                    "Diagnostic publisher failed"
            );
        };

        CircuitBreaker failingBreaker =
                new CircuitBreaker(
                        configuration,
                        clock::get,
                        "payment-1",
                        failingPublisher
                );

        for (int i = 0; i < 3; i++) {

            assertDoesNotThrow(
                    () -> failingBreaker.recordFailure(
                            failingBreaker.tryAcquirePermission()
                                    .orElseThrow()
                    )
            );
        }

        assertEquals(
                CircuitBreakerState.OPEN,
                failingBreaker.getState()
        );

        expireCooldown();

        CircuitBreaker.Permission permission =
                failingBreaker.tryAcquirePermission()
                        .orElseThrow();

        failingBreaker.recordSuccess(permission);

        assertEquals(
                CircuitBreakerState.CLOSED,
                failingBreaker.getState()
        );
    }

    @Test
    void shouldAttachRegistryServiceIdToEvents() {

        CircuitBreakerRegistry registry =
                new CircuitBreakerRegistry(
                        configuration,
                        publisher
                );

        CircuitBreaker inventoryBreaker =
                registry.getOrCreate("inventory-1");

        for (int i = 0; i < 3; i++) {

            inventoryBreaker.recordFailure(
                    inventoryBreaker.tryAcquirePermission()
                            .orElseThrow()
            );
        }

        assertEquals(
                "inventory-1",
                lastEvent().serviceId()
        );
    }

    @Test
    void shouldPublishEventsForCustomRegisteredBreaker() {

        CircuitBreakerRegistry registry =
                new CircuitBreakerRegistry(
                        configuration,
                        publisher
                );

        assertTrue(
                registry.register(
                        "inventory-1",
                        new CircuitBreakerConfiguration(
                                1,
                                Duration.ofSeconds(5)
                        )
                )
        );

        CircuitBreaker customBreaker =
                registry.getOrCreate("inventory-1");

        customBreaker.recordFailure(
                customBreaker.tryAcquirePermission()
                        .orElseThrow()
        );

        assertEquals(
                PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                lastEvent().type()
        );

        assertEquals(
                "inventory-1",
                lastEvent().serviceId()
        );
    }

    @Test
    void shouldNotPublishRetryForImmediateSuccess()
            throws Exception {

        RetryExecutor executor =
                createRetryExecutor(3);

        String result = executor.execute(
                "payment-1",
                () -> "SUCCESS",
                exception -> true
        );

        assertEquals("SUCCESS", result);

        assertEquals(0, store.size());
    }

    @Test
    void shouldPublishRetryScheduledAndSucceeded()
            throws Exception {

        RetryExecutor executor =
                createRetryExecutor(3);

        AtomicInteger attempts =
                new AtomicInteger();

        String result = executor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 1) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "SUCCESS";
                },
                exception -> true
        );

        assertEquals("SUCCESS", result);

        assertEquals(
                List.of(
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_SUCCEEDED
                ),
                eventTypes()
        );

        assertEquals(
                "100",
                store.snapshot()
                        .getFirst()
                        .metadata()
                        .get("delayMillis")
        );

        assertEquals(
                "2",
                lastEvent().metadata().get("attempts")
        );
    }

    @Test
    void shouldCorrelateRetryExecutionEvents()
            throws Exception {

        RetryExecutor executor =
                createRetryExecutor(3);

        AtomicInteger attempts =
                new AtomicInteger();

        executor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() < 3) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "SUCCESS";
                },
                exception -> true
        );

        List<PhoenixEvent> events =
                store.snapshot();

        assertEquals(3, events.size());

        String executionId =
                events.getFirst()
                        .metadata()
                        .get("executionId");

        assertNotNull(executionId);

        assertTrue(
                events.stream()
                        .allMatch(event ->
                                executionId.equals(
                                        event.metadata()
                                                .get("executionId")
                                )
                        )
        );
    }

    @Test
    void shouldPublishRetryExhaustion() {

        RetryExecutor executor =
                createRetryExecutor(3);

        IOException expected =
                new IOException("Persistent failure");

        IOException actual = assertThrows(
                IOException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw expected;
                        },
                        exception -> true
                )
        );

        assertSame(expected, actual);

        assertEquals(
                List.of(
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_EXHAUSTED
                ),
                eventTypes()
        );

        assertEquals(
                "3",
                lastEvent().metadata().get("attempts")
        );
    }

    @Test
    void shouldNotScheduleNonRetryableException() {

        RetryExecutor executor =
                createRetryExecutor(3);

        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw new IllegalArgumentException(
                                    "Invalid request"
                            );
                        },
                        exception -> false
                )
        );

        assertEquals(0, store.size());
    }

    @Test
    void shouldNotScheduleRetryAfterInterruption() {

        RetryExecutor executor =
                createRetryExecutor(3);

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            "payment-1",
                            () -> {
                                throw new InterruptedException(
                                        "Interrupted operation"
                                );
                            },
                            exception -> true
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(0, store.size());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPreserveRetryOutcomeWhenPublisherFails()
            throws Exception {

        RetryExecutor executor =
                new RetryExecutor(
                        new ExponentialBackoffPolicy(
                                3,
                                Duration.ofMillis(100),
                                Duration.ofSeconds(1),
                                2
                        ),
                        duration -> {},
                        event -> {
                            throw new IllegalStateException(
                                    "Diagnostic publisher failed"
                            );
                        }
                );

        AtomicInteger attempts =
                new AtomicInteger();

        String result = executor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 1) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "SUCCESS";
                },
                exception -> true
        );

        assertEquals("SUCCESS", result);

        assertEquals(2, attempts.get());
    }

    @Test
    void shouldPublishCombinedResilienceTimeline() {

        CircuitBreakerRegistry registry =
                new CircuitBreakerRegistry(
                        configuration,
                        publisher
                );

        ResilientExecutor executor =
                new ResilientExecutor(
                        registry,
                        createRetryExecutor(5)
                );

        AtomicInteger attempts =
                new AtomicInteger();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {

                            attempts.incrementAndGet();

                            throw new IOException(
                                    "Service unavailable"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(3, attempts.get());

        assertEquals(
                List.of(
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED
                ),
                eventTypes()
        );

        assertTrue(
                store.snapshot()
                        .stream()
                        .allMatch(event ->
                                event.serviceId().equals("payment-1")
                        )
        );
    }

    @Test
    void shouldRejectNullEventPublishers() {

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreaker(
                        configuration,
                        "payment-1",
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreakerRegistry(
                        configuration,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new RetryExecutor(
                        new ExponentialBackoffPolicy(
                                3,
                                Duration.ofMillis(100),
                                Duration.ofSeconds(1),
                                2
                        ),
                        duration -> {},
                        null
                )
        );
    }
}
