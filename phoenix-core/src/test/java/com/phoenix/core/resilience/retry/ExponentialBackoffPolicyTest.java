
package com.phoenix.core.resilience.retry;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class ExponentialBackoffPolicyTest {

    private final ExponentialBackoffPolicy policy =
            new ExponentialBackoffPolicy(
                    5,
                    Duration.ofMillis(100),
                    Duration.ofSeconds(1),
                    2
            );

    @Test
    void shouldCreateValidPolicy() {

        assertEquals(5, policy.maxAttempts());

        assertEquals(
                Duration.ofMillis(100),
                policy.initialDelay()
        );

        assertEquals(
                Duration.ofSeconds(1),
                policy.maxDelay()
        );

        assertEquals(2, policy.multiplier());
    }

    @Test
    void shouldAllowSingleAttemptWithoutRetries() {

        assertDoesNotThrow(
                () -> new ExponentialBackoffPolicy(
                        1,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        2
                )
        );
    }

    @Test
    void shouldReturnInitialDelayForFirstRetry() {

        assertEquals(
                Duration.ofMillis(100),
                policy.calculateDelay(1)
        );
    }

    @Test
    void shouldIncreaseDelayExponentially() {

        assertEquals(
                Duration.ofMillis(200),
                policy.calculateDelay(2)
        );

        assertEquals(
                Duration.ofMillis(400),
                policy.calculateDelay(3)
        );

        assertEquals(
                Duration.ofMillis(800),
                policy.calculateDelay(4)
        );
    }

    @Test
    void shouldCapDelayAtMaximum() {

        assertEquals(
                Duration.ofSeconds(1),
                policy.calculateDelay(5)
        );

        assertEquals(
                Duration.ofSeconds(1),
                policy.calculateDelay(6)
        );
    }

    @Test
    void shouldSupportCustomMultiplier() {

        ExponentialBackoffPolicy customPolicy =
                new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(10),
                        3
                );

        assertEquals(
                Duration.ofMillis(300),
                customPolicy.calculateDelay(2)
        );

        assertEquals(
                Duration.ofMillis(900),
                customPolicy.calculateDelay(3)
        );
    }

    @Test
    void shouldSupportEqualInitialAndMaximumDelay() {

        ExponentialBackoffPolicy fixedPolicy =
                new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofMillis(100),
                        2
                );

        assertEquals(
                Duration.ofMillis(100),
                fixedPolicy.calculateDelay(10)
        );
    }

    @Test
    void shouldHandleExactMaximumDelayBoundary() {

        ExponentialBackoffPolicy boundaryPolicy =
                new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofMillis(400),
                        2
                );

        assertEquals(
                Duration.ofMillis(400),
                boundaryPolicy.calculateDelay(3)
        );

        assertEquals(
                Duration.ofMillis(400),
                boundaryPolicy.calculateDelay(4)
        );
    }

    @Test
    void shouldPreventMultiplicationOverflow() {

        ExponentialBackoffPolicy largePolicy =
                new ExponentialBackoffPolicy(
                        5,
                        Duration.ofNanos(Long.MAX_VALUE / 2 + 1),
                        Duration.ofNanos(Long.MAX_VALUE),
                        2
                );

        assertEquals(
                Duration.ofNanos(Long.MAX_VALUE),
                largePolicy.calculateDelay(2)
        );
    }

    @Test
    void shouldHandleExtremelyLargeRetryNumber() {

        assertEquals(
                Duration.ofSeconds(1),
                policy.calculateDelay(Integer.MAX_VALUE)
        );
    }

    @Test
    void shouldRejectInvalidMaximumAttempts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        0,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        2
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        -1,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        2
                )
        );
    }

    @Test
    void shouldRejectNullInitialDelay() {

        assertThrows(
                NullPointerException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        null,
                        Duration.ofSeconds(1),
                        2
                )
        );
    }

    @Test
    void shouldRejectNullMaximumDelay() {

        assertThrows(
                NullPointerException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        null,
                        2
                )
        );
    }

    @Test
    void shouldRejectNonPositiveInitialDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ZERO,
                        Duration.ofSeconds(1),
                        2
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(-100),
                        Duration.ofSeconds(1),
                        2
                )
        );
    }

    @Test
    void shouldRejectNonPositiveMaximumDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ZERO,
                        2
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(-1),
                        2
                )
        );
    }

    @Test
    void shouldRejectMaximumDelayBelowInitialDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(1),
                        2
                )
        );
    }

    @Test
    void shouldRejectInvalidMultiplier() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        1
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(1),
                        0
                )
        );
    }

    @Test
    void shouldRejectInvalidRetryNumber() {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateDelay(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateDelay(-1)
        );
    }

    @Test
    void shouldRejectDurationConversionOverflow() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExponentialBackoffPolicy(
                        5,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(Long.MAX_VALUE),
                        2
                )
        );
    }

    @Test
    void shouldSupportNanosecondPrecision() {

        ExponentialBackoffPolicy precisePolicy =
                new ExponentialBackoffPolicy(
                        5,
                        Duration.ofNanos(1),
                        Duration.ofNanos(100),
                        2
                );

        assertEquals(
                Duration.ofNanos(4),
                precisePolicy.calculateDelay(3)
        );
    }
}
