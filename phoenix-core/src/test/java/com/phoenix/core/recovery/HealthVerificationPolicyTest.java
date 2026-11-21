
package com.phoenix.core.recovery;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class HealthVerificationPolicyTest {

    @Test
    void shouldCreateValidPolicy() {
        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(1)
                );

        assertEquals(5, policy.maxAttempts());
        assertEquals(Duration.ofSeconds(1), policy.retryDelay());
    }

    @Test
    void shouldAllowSingleAttempt() {
        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        1,
                        Duration.ZERO
                );

        assertEquals(1, policy.maxAttempts());
        assertEquals(Duration.ZERO, policy.retryDelay());
    }

    @Test
    void shouldRejectZeroAttempts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HealthVerificationPolicy(
                        0,
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNegativeAttempts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HealthVerificationPolicy(
                        -1,
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNegativeRetryDelay() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(-100)
                )
        );
    }

    @Test
    void shouldRejectNullRetryDelay() {
        assertThrows(
                NullPointerException.class,
                () -> new HealthVerificationPolicy(
                        3,
                        null
                )
        );
    }

    @Test
    void shouldAllowZeroRetryDelay() {
        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ZERO
                );

        assertEquals(Duration.ZERO, policy.retryDelay());
    }


    @Test
    void shouldCreatePolicyWithCustomTimeout() {
        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(10)
                );

        assertEquals(5, policy.maxAttempts());
        assertEquals(Duration.ofSeconds(1), policy.retryDelay());
        assertEquals(Duration.ofSeconds(10), policy.verificationTimeout());
    }

    @Test
    void shouldUseDefaultTimeoutWithTwoArgumentConstructor() {
        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(200)
                );

        assertEquals(
                Duration.ofSeconds(30),
                policy.verificationTimeout()
        );
    }

    @Test
    void shouldRejectZeroVerificationTimeout() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(100),
                        Duration.ZERO
                )
        );
    }

    @Test
    void shouldRejectNegativeVerificationTimeout() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void shouldRejectNullVerificationTimeout() {
        assertThrows(
                NullPointerException.class,
                () -> new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(100),
                        null
                )
        );
    }

}
