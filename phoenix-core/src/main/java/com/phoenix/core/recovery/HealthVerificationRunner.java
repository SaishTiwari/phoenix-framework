
package com.phoenix.core.recovery;

import com.phoenix.core.monitoring.health.ActiveHealthChecker;

import java.util.Objects;

public class HealthVerificationRunner {

    private final ActiveHealthChecker healthChecker;
    private final HealthVerificationPolicy policy;
    private final VerificationDelay delay;

    public HealthVerificationRunner(
            ActiveHealthChecker healthChecker,
            HealthVerificationPolicy policy,
            VerificationDelay delay) {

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
    }

    public boolean verify(String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        for (int attempt = 1; attempt <= policy.maxAttempts(); attempt++) {

            if (Thread.currentThread().isInterrupted()) {
                return false;
            }

            if (healthChecker.checkHealth(serviceId)) {
                return true;
            }

            if (attempt < policy.maxAttempts()) {
                try {
                    delay.waitFor(policy.retryDelay());
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }

        return false;
    }
}
