
package com.phoenix.core.recovery;

public record RecoveryStatistics(
        long totalAttempts,
        long successfulAttempts,
        long failedAttempts,
        long pendingVerificationAttempts,
        long consecutiveFailures,
        long cooldownRejections,
        long duplicateRejections) {

    public static RecoveryStatistics empty() {

        return new RecoveryStatistics(
                0, 0, 0, 0, 0, 0, 0
        );
    }

    public double successRate() {

        if (totalAttempts == 0) {

            return 0.0;
        }

        return (double) successfulAttempts
                / totalAttempts;
    }
}
