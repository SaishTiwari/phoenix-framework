
package com.phoenix.core.recovery;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VerificationResultTest {

    @Test
    void shouldCreateSuccessfulVerificationResult() {
        VerificationResult result = new VerificationResult(
                VerificationStatus.VERIFIED,
                2
        );

        assertEquals(VerificationStatus.VERIFIED, result.status());
        assertEquals(2, result.attemptsPerformed());
        assertTrue(result.verified());
    }

    @Test
    void shouldCreateAttemptsExhaustedResult() {
        VerificationResult result = new VerificationResult(
                VerificationStatus.ATTEMPTS_EXHAUSTED,
                5
        );

        assertEquals(
                VerificationStatus.ATTEMPTS_EXHAUSTED,
                result.status()
        );

        assertEquals(5, result.attemptsPerformed());
        assertFalse(result.verified());
    }

    @Test
    void shouldCreateTimedOutResult() {
        VerificationResult result = new VerificationResult(
                VerificationStatus.TIMED_OUT,
                3
        );

        assertEquals(VerificationStatus.TIMED_OUT, result.status());
        assertEquals(3, result.attemptsPerformed());
        assertFalse(result.verified());
    }

    @Test
    void shouldCreateInterruptedResult() {
        VerificationResult result = new VerificationResult(
                VerificationStatus.INTERRUPTED,
                1
        );

        assertEquals(VerificationStatus.INTERRUPTED, result.status());
        assertFalse(result.verified());
    }

    @Test
    void shouldAllowZeroAttemptsWhenInterrupted() {
        VerificationResult result = new VerificationResult(
                VerificationStatus.INTERRUPTED,
                0
        );

        assertEquals(0, result.attemptsPerformed());
        assertFalse(result.verified());
    }

    @Test
    void shouldRejectNegativeAttempts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerificationResult(
                        VerificationStatus.TIMED_OUT,
                        -1
                )
        );
    }

    @Test
    void shouldRejectSuccessfulResultWithZeroAttempts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerificationResult(
                        VerificationStatus.VERIFIED,
                        0
                )
        );
    }

    @Test
    void shouldRejectNullStatus() {
        assertThrows(
                NullPointerException.class,
                () -> new VerificationResult(
                        null,
                        2
                )
        );
    }
}
