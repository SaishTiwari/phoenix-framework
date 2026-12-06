
package com.phoenix.core.resilience.retry;

import java.time.Duration;
import java.util.Objects;

public record ExponentialBackoffPolicy(
        int maxAttempts,
        Duration initialDelay,
        Duration maxDelay,
        int multiplier) {

    public ExponentialBackoffPolicy {

        if (maxAttempts < 1) {
            throw new IllegalArgumentException(
                    "Maximum attempts must be at least one"
            );
        }

        Objects.requireNonNull(
                initialDelay,
                "Initial delay must not be null"
        );

        Objects.requireNonNull(
                maxDelay,
                "Maximum delay must not be null"
        );

        if (initialDelay.isZero()
                || initialDelay.isNegative()) {

            throw new IllegalArgumentException(
                    "Initial delay must be positive"
            );
        }

        if (maxDelay.isZero()
                || maxDelay.isNegative()) {

            throw new IllegalArgumentException(
                    "Maximum delay must be positive"
            );
        }

        if (maxDelay.compareTo(initialDelay) < 0) {

            throw new IllegalArgumentException(
                    "Maximum delay must not be less than initial delay"
            );
        }

        if (multiplier < 2) {

            throw new IllegalArgumentException(
                    "Multiplier must be at least two"
            );
        }

        try {

            initialDelay.toNanos();
            maxDelay.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "Delay exceeds supported range",
                    exception
            );
        }
    }

    public Duration calculateDelay(int retryNumber) {

        if (retryNumber < 1) {

            throw new IllegalArgumentException(
                    "Retry number must be at least one"
            );
        }

        long delayNanos = initialDelay.toNanos();

        long maximumNanos = maxDelay.toNanos();

        for (int i = 1; i < retryNumber; i++) {

            if (delayNanos >= maximumNanos) {
                return maxDelay;
            }

            if (delayNanos > maximumNanos / multiplier) {
                return maxDelay;
            }

            delayNanos *= multiplier;
        }

        return Duration.ofNanos(delayNanos);
    }
}
