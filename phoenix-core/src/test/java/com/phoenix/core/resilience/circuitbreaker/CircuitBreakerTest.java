
package com.phoenix.core.resilience.circuitbreaker;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBreakerTest {

    private final AtomicLong clock = new AtomicLong();

    private final CircuitBreakerConfiguration configuration =
            new CircuitBreakerConfiguration(
                    3,
                    Duration.ofSeconds(10)
            );

    private final CircuitBreaker breaker =
            new CircuitBreaker(
                    configuration,
                    clock::get
            );

    private CircuitBreaker.Permission acquirePermission() {

        return breaker.tryAcquirePermission()
                .orElseThrow();
    }

    private void recordFailure() {

        breaker.recordFailure(acquirePermission());
    }

    private void openCircuit() {

        recordFailure();
        recordFailure();
        recordFailure();

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );
    }

    private void advanceTime(Duration duration) {

        clock.addAndGet(duration.toNanos());
    }

    @Test
    void shouldInitiallyBeClosed() {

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
    void shouldPermitRequestsWhenClosed() {

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );
    }

    @Test
    void shouldCountConsecutiveFailures() {

        recordFailure();
        recordFailure();

        assertEquals(
                2,
                breaker.getConsecutiveFailures()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );
    }

    @Test
    void shouldResetFailuresAfterSuccessfulRequest() {

        recordFailure();
        recordFailure();

        breaker.recordSuccess(acquirePermission());

        assertEquals(
                0,
                breaker.getConsecutiveFailures()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );
    }

    @Test
    void shouldOpenAfterFailureThreshold() {

        openCircuit();

        assertEquals(
                3,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldRejectRequestsWhileOpen() {

        openCircuit();

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );
    }

    @Test
    void shouldRejectRequestsBeforeCooldownExpires() {

        openCircuit();

        advanceTime(
                Duration.ofSeconds(10).minusNanos(1)
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );
    }

    @Test
    void shouldEnterHalfOpenAtCooldownBoundary() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );

        assertEquals(
                CircuitBreakerState.HALF_OPEN,
                breaker.getState()
        );
    }

    @Test
    void shouldAllowOnlyOneHalfOpenTrial() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );
    }

    @Test
    void shouldCloseAfterSuccessfulHalfOpenTrial() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        breaker.recordSuccess(acquirePermission());

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );

        assertEquals(
                0,
                breaker.getConsecutiveFailures()
        );

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );
    }

    @Test
    void shouldReopenAfterFailedHalfOpenTrial() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        breaker.recordFailure(acquirePermission());

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );
    }

    @Test
    void shouldRestartCooldownAfterFailedTrial() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        breaker.recordFailure(acquirePermission());

        advanceTime(Duration.ofSeconds(9));

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        advanceTime(Duration.ofSeconds(1));

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );

        assertEquals(
                CircuitBreakerState.HALF_OPEN,
                breaker.getState()
        );
    }

    @Test
    void shouldReleaseAbandonedHalfOpenTrial() {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        CircuitBreaker.Permission permission =
                acquirePermission();

        breaker.releasePermission(permission);

        assertEquals(
                CircuitBreakerState.HALF_OPEN,
                breaker.getState()
        );

        assertTrue(
                breaker.tryAcquirePermission().isPresent()
        );
    }

    @Test
    void shouldNotCountReleasedPermissionAsFailure() {

        CircuitBreaker.Permission permission =
                acquirePermission();

        breaker.releasePermission(permission);

        assertEquals(
                0,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldIgnoreDuplicateFailureOutcome() {

        CircuitBreaker.Permission permission =
                acquirePermission();

        breaker.recordFailure(permission);
        breaker.recordFailure(permission);

        assertEquals(
                1,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldIgnoreOutcomeAfterPermissionRelease() {

        CircuitBreaker.Permission permission =
                acquirePermission();

        breaker.releasePermission(permission);

        breaker.recordFailure(permission);

        assertEquals(
                0,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldIgnoreStaleSuccessAfterCircuitOpens() {

        CircuitBreaker.Permission stalePermission =
                acquirePermission();

        openCircuit();

        breaker.recordSuccess(stalePermission);

        assertEquals(
                CircuitBreakerState.OPEN,
                breaker.getState()
        );

        assertEquals(
                3,
                breaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldIgnoreStaleFailureAfterRecovery() {

        CircuitBreaker.Permission stalePermission =
                acquirePermission();

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        breaker.recordSuccess(acquirePermission());

        breaker.recordFailure(stalePermission);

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
    void shouldIgnoreStaleSuccessDuringHalfOpenTrial() {

        CircuitBreaker.Permission stalePermission =
                acquirePermission();

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        CircuitBreaker.Permission trial =
                acquirePermission();

        breaker.recordSuccess(stalePermission);

        assertEquals(
                CircuitBreakerState.HALF_OPEN,
                breaker.getState()
        );

        assertTrue(
                breaker.tryAcquirePermission().isEmpty()
        );

        breaker.recordSuccess(trial);

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );
    }

    @Test
    void shouldRejectPermissionFromAnotherBreaker() {

        CircuitBreaker anotherBreaker =
                new CircuitBreaker(
                        configuration,
                        clock::get
                );

        CircuitBreaker.Permission permission =
                anotherBreaker.tryAcquirePermission()
                        .orElseThrow();

        assertThrows(
                IllegalArgumentException.class,
                () -> breaker.recordSuccess(permission)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> breaker.recordFailure(permission)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> breaker.releasePermission(permission)
        );

        anotherBreaker.recordFailure(permission);

        assertEquals(
                1,
                anotherBreaker.getConsecutiveFailures()
        );
    }

    @Test
    void shouldRejectNullPermissions() {

        assertThrows(
                NullPointerException.class,
                () -> breaker.recordSuccess(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> breaker.recordFailure(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> breaker.releasePermission(null)
        );
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreaker(null)
        );
    }

    @Test
    void shouldRejectNullClock() {

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreaker(
                        configuration,
                        null
                )
        );
    }

    @Test
    void shouldExposeConfiguration() {

        assertSame(
                configuration,
                breaker.getConfiguration()
        );
    }

    @Test
    void shouldAdmitOnlyOneConcurrentHalfOpenTrial()
            throws Exception {

        openCircuit();

        advanceTime(Duration.ofSeconds(10));

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<Optional<CircuitBreaker.Permission>> first =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Start signal timed out"
                            );
                        }

                        return breaker.tryAcquirePermission();
                    });

            Future<Optional<CircuitBreaker.Permission>> second =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Start signal timed out"
                            );
                        }

                        return breaker.tryAcquirePermission();
                    });

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS)
            );

            start.countDown();

            Optional<CircuitBreaker.Permission> firstResult =
                    first.get(5, TimeUnit.SECONDS);

            Optional<CircuitBreaker.Permission> secondResult =
                    second.get(5, TimeUnit.SECONDS);

            assertNotEquals(
                    firstResult.isPresent(),
                    secondResult.isPresent()
            );

            assertEquals(
                    CircuitBreakerState.HALF_OPEN,
                    breaker.getState()
            );

            CircuitBreaker.Permission admittedPermission =
                    firstResult.orElseGet(
                            secondResult::orElseThrow
                    );

            breaker.recordSuccess(admittedPermission);

            assertEquals(
                    CircuitBreakerState.CLOSED,
                    breaker.getState()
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
