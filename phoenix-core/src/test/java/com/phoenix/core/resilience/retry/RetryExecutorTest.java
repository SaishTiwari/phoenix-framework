
package com.phoenix.core.resilience.retry;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RetryExecutorTest {

    private final List<Duration> delays =
            new ArrayList<>();

    private final ExponentialBackoffPolicy policy =
            new ExponentialBackoffPolicy(
                    4,
                    Duration.ofMillis(100),
                    Duration.ofSeconds(1),
                    2
            );

    private final RetryExecutor executor =
            new RetryExecutor(
                    policy,
                    duration -> delays.add(duration)
            );

    @Test
    void shouldReturnSuccessfulResultImmediately()
            throws Exception {

        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(
                () -> {
                    attempts.incrementAndGet();
                    return "SUCCESS";
                },
                exception -> true
        );

        assertEquals("SUCCESS", result);
        assertEquals(1, attempts.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldRetryAfterTemporaryFailure()
            throws Exception {

        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(
                () -> {

                    if (attempts.incrementAndGet() == 1) {
                        throw new IOException(
                                "Temporary connection failure"
                        );
                    }

                    return "RECOVERED";
                },
                exception -> exception instanceof IOException
        );

        assertEquals("RECOVERED", result);
        assertEquals(2, attempts.get());

        assertEquals(
                List.of(Duration.ofMillis(100)),
                delays
        );
    }

    @Test
    void shouldApplyExponentialBackoff()
            throws Exception {

        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(
                () -> {

                    if (attempts.incrementAndGet() < 4) {
                        throw new IOException(
                                "Service unavailable"
                        );
                    }

                    return "RECOVERED";
                },
                exception -> true
        );

        assertEquals("RECOVERED", result);
        assertEquals(4, attempts.get());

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
    void shouldStopAfterMaximumAttempts() {

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                IOException.class,
                () -> executor.execute(
                        () -> {
                            attempts.incrementAndGet();
                            throw new IOException(
                                    "Service unavailable"
                            );
                        },
                        exception -> true
                )
        );

        assertEquals(4, attempts.get());
        assertEquals(3, delays.size());
    }

    @Test
    void shouldPropagateFinalException() {

        AtomicInteger attempts = new AtomicInteger();

        IOException finalException =
                new IOException("Final failure");

        IOException actual = assertThrows(
                IOException.class,
                () -> executor.execute(
                        () -> {

                            if (attempts.incrementAndGet() == 4) {
                                throw finalException;
                            }

                            throw new IOException(
                                    "Temporary failure"
                            );
                        },
                        exception -> true
                )
        );

        assertSame(finalException, actual);
    }

    @Test
    void shouldNotRetryNonRetryableException() {

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        () -> {
                            attempts.incrementAndGet();
                            throw new IllegalArgumentException(
                                    "Invalid request"
                            );
                        },
                        exception -> exception instanceof IOException
                )
        );

        assertEquals(1, attempts.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldStopWhenExceptionBecomesNonRetryable() {

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                IllegalArgumentException.class,
                () -> executor.execute(
                        () -> {

                            if (attempts.incrementAndGet() == 1) {
                                throw new IOException(
                                        "Temporary failure"
                                );
                            }

                            throw new IllegalArgumentException(
                                    "Invalid request"
                            );
                        },
                        exception -> exception instanceof IOException
                )
        );

        assertEquals(2, attempts.get());
        assertEquals(1, delays.size());
    }

    @Test
    void shouldSupportSingleAttemptPolicy() {

        RetryExecutor singleAttemptExecutor =
                new RetryExecutor(
                        new ExponentialBackoffPolicy(
                                1,
                                Duration.ofMillis(100),
                                Duration.ofSeconds(1),
                                2
                        ),
                        duration -> delays.add(duration)
                );

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                IOException.class,
                () -> singleAttemptExecutor.execute(
                        () -> {
                            attempts.incrementAndGet();
                            throw new IOException("Unavailable");
                        },
                        exception -> true
                )
        );

        assertEquals(1, attempts.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldSupportGenericReturnTypes()
            throws Exception {

        Integer result = executor.execute(
                () -> 42,
                exception -> true
        );

        assertEquals(Integer.valueOf(42), result);
    }

    @Test
    void shouldSupportNullResult()
            throws Exception {

        Object result = executor.execute(
                () -> null,
                exception -> true
        );

        assertNull(result);
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldStopBeforeExecutionWhenInterrupted() {

        AtomicInteger attempts = new AtomicInteger();

        try {

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            () -> {
                                attempts.incrementAndGet();
                                return "SUCCESS";
                            },
                            exception -> true
                    )
            );

            assertEquals(0, attempts.get());
            assertTrue(Thread.currentThread().isInterrupted());
            assertTrue(delays.isEmpty());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPreserveInterruptionFromOperation() {

        AtomicInteger attempts = new AtomicInteger();

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            () -> {
                                attempts.incrementAndGet();
                                throw new InterruptedException(
                                        "Operation interrupted"
                                );
                            },
                            exception -> true
                    )
            );

            assertEquals(1, attempts.get());
            assertTrue(Thread.currentThread().isInterrupted());
            assertTrue(delays.isEmpty());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPreserveInterruptionDuringBackoff() {

        AtomicInteger attempts = new AtomicInteger();

        RetryExecutor interruptedExecutor =
                new RetryExecutor(
                        policy,
                        duration -> {
                            throw new InterruptedException(
                                    "Backoff interrupted"
                            );
                        }
                );

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> interruptedExecutor.execute(
                            () -> {
                                attempts.incrementAndGet();
                                throw new IOException(
                                        "Temporary failure"
                                );
                            },
                            exception -> true
                    )
            );

            assertEquals(1, attempts.get());
            assertTrue(Thread.currentThread().isInterrupted());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldDetectInterruptionAfterOperationReturns() {

        try {

            assertThrows(
                    InterruptedException.class,
                    () -> executor.execute(
                            () -> {
                                Thread.currentThread().interrupt();
                                return "SUCCESS";
                            },
                            exception -> true
                    )
            );

            assertTrue(Thread.currentThread().isInterrupted());
            assertTrue(delays.isEmpty());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldNotRetryErrors() {

        AtomicInteger attempts = new AtomicInteger();

        assertThrows(
                AssertionError.class,
                () -> executor.execute(
                        () -> {
                            attempts.incrementAndGet();
                            throw new AssertionError(
                                    "Unexpected error"
                            );
                        },
                        exception -> true
                )
        );

        assertEquals(1, attempts.get());
        assertTrue(delays.isEmpty());
    }

    @Test
    void shouldRejectNullPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new RetryExecutor(null)
        );
    }

    @Test
    void shouldRejectNullDelay() {

        assertThrows(
                NullPointerException.class,
                () -> new RetryExecutor(policy, null)
        );
    }

    @Test
    void shouldRejectNullOperation() {

        assertThrows(
                NullPointerException.class,
                () -> executor.execute(
                        null,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullRetryCondition() {

        assertThrows(
                NullPointerException.class,
                () -> executor.execute(
                        () -> "SUCCESS",
                        null
                )
        );
    }

    @Test
    void shouldExposeBackoffPolicy() {

        assertSame(
                policy,
                executor.getPolicy()
        );
    }
}
