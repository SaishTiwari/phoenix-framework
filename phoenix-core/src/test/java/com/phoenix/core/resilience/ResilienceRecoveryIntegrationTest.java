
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ResilienceRecoveryIntegrationTest {

    private final AtomicLong clock = new AtomicLong();

    private final CircuitBreakerConfiguration configuration =
            new CircuitBreakerConfiguration(
                    2,
                    Duration.ofSeconds(10)
            );

    private final CircuitBreaker breaker =
            new CircuitBreaker(
                    configuration,
                    clock::get
            );

    private final CircuitBreakerRegistry registry =
            new CircuitBreakerRegistry(configuration) {

                @Override
                public CircuitBreaker getOrCreate(
                        String serviceId) {

                    return breaker;
                }
            };

    private final RetryExecutor retryExecutor =
            new RetryExecutor(
                    new ExponentialBackoffPolicy(
                            1,
                            Duration.ofMillis(100),
                            Duration.ofSeconds(1),
                            2
                    ),
                    duration -> {}
            );

    private final ResilientExecutor executor =
            new ResilientExecutor(
                    registry,
                    retryExecutor
            );

    private void openCircuit() {

        for (int i = 0; i < 2; i++) {

            breaker.recordFailure(
                    breaker.tryAcquirePermission()
                            .orElseThrow()
            );
        }

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );
    }

    private void expireCooldown() {

        clock.addAndGet(
                Duration.ofSeconds(10).toNanos()
        );
    }

    @Test
    void shouldRecoverThroughSuccessfulTrial()
            throws Exception {

        openCircuit();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> "SUCCESS",
                        exception -> true,
                        exception -> true
                )
        );

        expireCooldown();

        String result = executor.execute(
                "payment-1",
                () -> {

                    assertEquals(
                            CircuitBreakerState.HALF_OPEN,
                            breaker.getState()
                    );

                    return "RECOVERED";
                },
                exception -> true,
                exception -> true
        );

        assertEquals("RECOVERED", result);

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );

        assertEquals(
                0,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldReopenCircuitAfterFailedTrial() {

        openCircuit();

        expireCooldown();

        assertThrows(
                IOException.class,
                () -> executor.execute(
                        "payment-1",
                        () -> {
                            throw new IOException(
                                    "Still unavailable"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );
    }

    @Test
    void shouldReleaseInterruptedRecoveryTrial()
            throws Exception {

        openCircuit();

        expireCooldown();

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            "payment-1",
                            () -> {
                                throw new InterruptedException(
                                        "Trial interrupted"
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
                    CircuitBreakerState.HALF_OPEN,
                    breaker.getState()
            );

        } finally {

            Thread.interrupted();
        }

        String result = executor.execute(
                "payment-1",
                () -> "RECOVERED",
                exception -> true,
                exception -> true
        );

        assertEquals("RECOVERED", result);

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );
    }

    @Test
    void shouldReleaseTrialAfterUnexpectedError() {

        openCircuit();

        expireCooldown();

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
                CircuitBreakerState.HALF_OPEN,
                breaker.getState()
        );

        Optional<CircuitBreaker.Permission> permission =
                breaker.tryAcquirePermission();

        assertTrue(permission.isPresent());

        breaker.releasePermission(
                permission.orElseThrow()
        );
    }
}
