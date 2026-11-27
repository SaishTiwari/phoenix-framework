
package com.phoenix.core.recovery;

import com.phoenix.core.monitoring.health.ActiveHealthChecker;

import java.time.Duration;
import java.util.Objects;

public class HealthVerificationRunner {

    private final ActiveHealthChecker healthChecker;
    private final HealthVerificationPolicy policy;
    private final VerificationDelay delay;
    private final VerificationClock clock;

    public HealthVerificationRunner(
            ActiveHealthChecker healthChecker,
            HealthVerificationPolicy policy,
            VerificationDelay delay) {

        this(
                healthChecker,
                policy,
                delay,
                new SystemVerificationClock()
        );
    }

    public HealthVerificationRunner(
            ActiveHealthChecker healthChecker,
            HealthVerificationPolicy policy,
            VerificationDelay delay,
            VerificationClock clock) {

        this.healthChecker = Objects.requireNonNull(
                healthChecker,
                "Health checker must not be null"
        );

        this.policy = Objects.requireNonNull(
                policy,
                "Verification policy must not be null"
        );

        this.delay = Objects.requireNonNull(
                delay,
                "Verification delay must not be null"
        );

        this.clock = Objects.requireNonNull(
                clock,
                "Verification clock must not be null"
        );
    }

    public boolean verify(String serviceId) {
        return verifyWithResult(serviceId).verified();
    }

    public VerificationResult verifyWithResult(String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        long startTime = clock.nanoTime();
        long timeoutNanos = policy.verificationTimeout().toNanos();
        int attemptsPerformed = 0;

        for (int attempt = 1; attempt <= policy.maxAttempts(); attempt++) {

            if (Thread.currentThread().isInterrupted()) {
                return new VerificationResult(
                        VerificationStatus.INTERRUPTED,
                        attemptsPerformed
                );
            }

            if (clock.nanoTime() - startTime >= timeoutNanos) {
                return new VerificationResult(
                        VerificationStatus.TIMED_OUT,
                        attemptsPerformed
                );
            }

            attemptsPerformed++;

            boolean healthy = healthChecker.probeHealth(serviceId);

            if (Thread.currentThread().isInterrupted()) {
                return new VerificationResult(
                        VerificationStatus.INTERRUPTED,
                        attemptsPerformed
                );
            }

            if (clock.nanoTime() - startTime >= timeoutNanos) {
                return new VerificationResult(
                        VerificationStatus.TIMED_OUT,
                        attemptsPerformed
                );
            }

            if (healthy) {
                return new VerificationResult(
                        VerificationStatus.VERIFIED,
                        attemptsPerformed
                );
            }

            if (attempt < policy.maxAttempts()) {

                long elapsedNanos = clock.nanoTime() - startTime;
                long remainingNanos = timeoutNanos - elapsedNanos;

                if (remainingNanos <= 0) {
                    return new VerificationResult(
                            VerificationStatus.TIMED_OUT,
                            attemptsPerformed
                    );
                }

                Duration waitDuration = policy.retryDelay();

                if (waitDuration.toNanos() > remainingNanos) {
                    waitDuration = Duration.ofNanos(remainingNanos);
                }

                try {
                    delay.waitFor(waitDuration);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();

                    return new VerificationResult(
                            VerificationStatus.INTERRUPTED,
                            attemptsPerformed
                    );
                }
            }
        }

        return new VerificationResult(
                VerificationStatus.ATTEMPTS_EXHAUSTED,
                attemptsPerformed
        );
    }
}
