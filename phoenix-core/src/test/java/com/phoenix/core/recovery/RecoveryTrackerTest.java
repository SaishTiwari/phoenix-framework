
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryTrackerTest {

    private AtomicLong clock;

    private RecoveryTracker tracker;

    @BeforeEach
    void setUp() {

        clock = new AtomicLong();

        tracker = new RecoveryTracker(
                RecoveryConfiguration.defaults(),
                clock::get
        );
    }

    private void advance(long seconds) {

        clock.addAndGet(
                Duration.ofSeconds(seconds).toNanos()
        );
    }

    @Test
    void shouldInitiallyAllowRecovery() {

        assertFalse(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldActivateCooldownAfterSuccess() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldActivateCooldownAfterFailure() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldActivateCooldownAfterPendingVerification() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.PENDING_VERIFICATION
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldRemainInCooldownBeforeBoundary() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        advance(29);

        assertTrue(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldAllowRecoveryAtCooldownBoundary() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        advance(30);

        assertFalse(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldRestartCooldownAfterAnotherAttempt() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        advance(30);

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldMaintainIndependentServiceCooldowns() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );

        assertFalse(
                tracker.isInCooldown("payment-2")
        );
    }

    @Test
    void shouldSupportDisabledCooldown() {

        RecoveryTracker disabled =
                new RecoveryTracker(
                        new RecoveryConfiguration(
                                Duration.ZERO
                        ),
                        clock::get
                );

        disabled.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        assertFalse(
                disabled.isInCooldown("payment-1")
        );
    }

    @Test
    void shouldTrackSuccessfulAttempts() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(1, statistics.totalAttempts());

        assertEquals(1, statistics.successfulAttempts());

        assertEquals(0, statistics.failedAttempts());
    }

    @Test
    void shouldTrackFailedAttempts() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(2, statistics.totalAttempts());

        assertEquals(2, statistics.failedAttempts());

        assertEquals(2, statistics.consecutiveFailures());
    }

    @Test
    void shouldResetConsecutiveFailuresAfterSuccess() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(0, statistics.consecutiveFailures());

        assertEquals(1, statistics.failedAttempts());
    }

    @Test
    void shouldTrackPendingVerificationSeparately() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.PENDING_VERIFICATION
        );

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(1, statistics.totalAttempts());

        assertEquals(
                1,
                statistics.pendingVerificationAttempts()
        );

        assertEquals(0, statistics.failedAttempts());

        assertEquals(0, statistics.successfulAttempts());
    }

    @Test
    void shouldPreserveFailureCountDuringPendingVerification() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.PENDING_VERIFICATION
        );

        assertEquals(
                1,
                tracker.getStatistics("payment-1")
                        .consecutiveFailures()
        );
    }

    @Test
    void shouldTrackCooldownRejectionsSeparately() {

        tracker.recordCooldownRejection("payment-1");

        tracker.recordCooldownRejection("payment-1");

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(2, statistics.cooldownRejections());

        assertEquals(0, statistics.totalAttempts());
    }

    @Test
    void shouldTrackDuplicateRejectionsSeparately() {

        tracker.recordDuplicateRejection("payment-1");

        RecoveryStatistics statistics =
                tracker.getStatistics("payment-1");

        assertEquals(1, statistics.duplicateRejections());

        assertEquals(0, statistics.totalAttempts());
    }

    @Test
    void shouldCalculateSuccessRate() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.PENDING_VERIFICATION
        );

        assertEquals(
                0.5,
                tracker.getStatistics("payment-1")
                        .successRate(),
                0.000001
        );
    }

    @Test
    void shouldReturnEmptyStatisticsForUnknownService() {

        assertEquals(
                RecoveryStatistics.empty(),
                tracker.getStatistics("unknown")
        );

        assertEquals(
                0,
                tracker.getTrackedServiceCount()
        );
    }

    @Test
    void shouldReturnZeroSuccessRateWithoutAttempts() {

        assertEquals(
                0.0,
                tracker.getStatistics("payment-1")
                        .successRate()
        );
    }

    @Test
    void shouldTrackMultipleServicesIndependently() {

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.SUCCEEDED
        );

        tracker.recordOutcome(
                "payment-2",
                RecoveryStatus.FAILED
        );

        assertEquals(
                2,
                tracker.getTrackedServiceCount()
        );

        assertEquals(
                1,
                tracker.getStatistics("payment-1")
                        .successfulAttempts()
        );

        assertEquals(
                1,
                tracker.getStatistics("payment-2")
                        .failedAttempts()
        );
    }

    @Test
    void shouldRejectNegativeCooldown() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RecoveryConfiguration(
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void shouldRejectCooldownOverflow() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RecoveryConfiguration(
                        Duration.ofSeconds(Long.MAX_VALUE)
                )
        );
    }

    @Test
    void shouldRejectNullCooldown() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryConfiguration(null)
        );
    }

    @Test
    void shouldRejectNullDependencies() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryTracker(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryTracker(
                        RecoveryConfiguration.defaults(),
                        null
                )
        );
    }

    @Test
    void shouldRejectInvalidRecordingArguments() {

        assertThrows(
                NullPointerException.class,
                () -> tracker.recordOutcome(
                        "payment-1",
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> tracker.recordOutcome(
                        null,
                        RecoveryStatus.FAILED
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> tracker.recordOutcome(
                        " ",
                        RecoveryStatus.FAILED
                )
        );
    }
}
