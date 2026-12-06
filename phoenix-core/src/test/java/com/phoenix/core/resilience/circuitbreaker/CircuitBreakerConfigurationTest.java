
package com.phoenix.core.resilience.circuitbreaker;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBreakerConfigurationTest {

    @Test
    void shouldCreateValidConfiguration() {

        CircuitBreakerConfiguration configuration =
                new CircuitBreakerConfiguration(
                        3,
                        Duration.ofSeconds(10)
                );

        assertEquals(
                3,
                configuration.failureThreshold()
        );

        assertEquals(
                Duration.ofSeconds(10),
                configuration.openDuration()
        );
    }

    @Test
    void shouldAllowMinimumFailureThreshold() {

        assertDoesNotThrow(
                () -> new CircuitBreakerConfiguration(
                        1,
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectZeroFailureThreshold() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CircuitBreakerConfiguration(
                        0,
                        Duration.ofSeconds(10)
                )
        );
    }

    @Test
    void shouldRejectNegativeFailureThreshold() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CircuitBreakerConfiguration(
                        -1,
                        Duration.ofSeconds(10)
                )
        );
    }

    @Test
    void shouldRejectNullOpenDuration() {

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreakerConfiguration(
                        3,
                        null
                )
        );
    }

    @Test
    void shouldRejectZeroOpenDuration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CircuitBreakerConfiguration(
                        3,
                        Duration.ZERO
                )
        );
    }

    @Test
    void shouldRejectNegativeOpenDuration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CircuitBreakerConfiguration(
                        3,
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void shouldRejectDurationThatOverflowsNanoseconds() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CircuitBreakerConfiguration(
                        3,
                        Duration.ofSeconds(Long.MAX_VALUE)
                )
        );
    }

    @Test
    void shouldAllowMinimumPositiveDuration() {

        assertDoesNotThrow(
                () -> new CircuitBreakerConfiguration(
                        1,
                        Duration.ofNanos(1)
                )
        );
    }
}
