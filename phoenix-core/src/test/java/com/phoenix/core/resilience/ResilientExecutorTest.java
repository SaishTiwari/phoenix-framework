
package com.phoenix.core.resilience;

import com.phoenix.core.resilience.circuitbreaker.CircuitBreaker;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerRegistry;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;
import com.phoenix.core.resilience.retry.RetryExecutor;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ResilientExecutorTest {

    private final List<Duration> delays =
            new ArrayList<>();

    private final CircuitBreakerRegistry registry =
            new CircuitBreakerRegistry(
                    new CircuitBreakerConfiguration(
                            3,
                            Duration.ofHours(1)
                    )
            );

    private final RetryExecutor retryExecutor =
            new RetryExecutor(
                    new ExponentialBackoffPolicy(
                            5,
                            Duration.ofMillis(100),
                            Duration.ofSeconds(1),
                            2
                    ),
                    duration -> delays.add(duration)
            );

    private final ResilientExecutor executor =
            new ResilientExecutor(
                    registry,
                    retryExecutor
            );

    private CircuitBreaker getBreaker() {

        return registry.getOrCreate("payment-1");
    }

    private void openCircuit() {

        CircuitBreaker breaker = getBreaker();

        for (int i = 0; i < 3; i++) {

            breaker.recordFailure(
                    breaker.tryAcquirePermission()
                            .orElseThrow()
            );
        }
    }

    @Test
    void shouldExecuteSuccessfulOperation()
            throws Exception {

        String result = executor.execute(
                "payment-1",
                () -> "SUCCESS",
                exception -> true,
                exception -> true
        );

        assertEquals("SUCCESS", result);

        assertEquals(
                CircuitBreakerState.CLOSED,
                getBreaker().getState()
        );

        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldRecoverAfterTemporaryFailure()
            throws Exception {

        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 1) {
                        throw new IOException("Unavailable");
                    }

                    return "RECOVERED";
                },
                exception -> exception instanceof IOException,
                exception -> exception instanceof IOException
        );

        assertEquals("RECOVERED", result);
        assertEquals(2, attempts.get());

        assertEquals(
                0,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                List.of(Duration.ofMillis(100)),
                delays
        );
    }

    @Test
    void shouldPreventRetriesFromBypassingOpenCircuit() {

        AtomicInteger attempts = new AtomicInteger();

        CircuitBreakerOpenException exception =
                assertThrows(
                        CircuitBreakerOpenException.class,
                        () -> executor.execute(
                                "payment-1",
                                () -> {
                                    attempts.incrementAndGet();
                                    throw new IOException(
                                            "Unavailable"
                                    );
                                },
                                failure -> true,
                                failure -> true
                        )
                );

        assertEquals("payment-1", exception.getServiceId());

        assertEquals(3, attempts.get());

        assertEquals(
                CircuitBreakerState.OPEN,
                getBreaker().getState()
        );

        assertEquals(
                3,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                List.of(
                        Duration.ofMillis(100),
                        Duration.ofMillis(200),
                        Duration.ofMillis(400)
                ),
                delays
        );
    }

    @Test
    void shouldRejectRequestWhenCircuitAlreadyOpen() {

        openCircuit();

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            attempts.incrementAndGet();
                            return "SUCCESS";
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(0, attempts.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldNotRetryCircuitBreakerRejection() {

        openCircuit();

        AtomicInteger predicateCalls = new AtomicInteger();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> "SUCCESS",
                        exception -> {
                            predicateCalls.incrementAndGet();
                            return true;
                        },
                        exception -> true
                )
        );

        assertEquals(0, predicateCalls.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldIgnoreNonServiceFailure() {

        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw new IllegalArgumentException(
                                    "Invalid request"
                            );
                        },
                        exception -> false,
                        exception -> exception instanceof IOException
                )
        );

        assertEquals(
                0,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                getBreaker().getState()
        );
    }

    @Test
    void shouldCountFailureWithoutRetrying() {

        assertThrows(
                IOException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw new IOException("Unavailable");
                        },
                        exception -> false,
                        exception -> true
                )
        );

        assertEquals(
                1,
                getBreaker().getConsecutiveFailures()
        );

        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldRetryWithoutCountingCircuitFailures() {

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                IOException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            attempts.incrementAndGet();
                            throw new IOException("Temporary error");
                        },
                        exception -> true,
                        exception -> false
                )
        );

        assertEquals(5, attempts.get());

        assertEquals(
                0,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                getBreaker().getState()
        );
    }

    @Test
    void shouldMaintainIndependentServiceCircuits()
            throws Exception {

        openCircuit();

        String result = executor.execute(
                "order-1",
                () -> "ORDER_SUCCESS",
                exception -> true,
                exception -> true
        );

        assertEquals("ORDER_SUCCESS", result);

        assertEquals(
                CircuitBreakerState.OPEN,
                getBreaker().getState()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                registry.getOrCreate("order-1").getState()
        );
    }

    @Test
    void shouldNotCountInterruptedOperationAsFailure() {

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            "payment-1",
                            () -> {
                                throw new InterruptedException(
                                        "Interrupted"
                                );
                            },
                            exception -> true,
                            exception -> true
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(
                    0,
                    getBreaker().getConsecutiveFailures()
            );

            assertTrue(delays.isEmpty());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldNotCountErrorsAsServiceFailures() {

        assertThrows(
                AssertionError.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw new AssertionError(
                                    "Unexpected error"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(
                0,
                getBreaker().getConsecutiveFailures()
        );

        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldRejectNullRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new ResilientExecutor(
                        null,
                        retryExecutor
                )
        );
    }

    @Test
    void shouldRejectNullRetryExecutor() {

        assertThrows(
                NullPointerException.class,
                () -> new ResilientExecutor(
                        registry,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullOperation() {

        assertThrows(
                NullPointerException.class,
                () -> executor.execute(
                        "payment-1",
                        null,
                        exception -> true,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullRetryCondition() {

        assertThrows(
                NullPointerException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> "SUCCESS",
                        null,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullFailureCondition() {

        assertThrows(
                NullPointerException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> "SUCCESS",
                        exception -> true,
                        null
                )
        );
    }
}
