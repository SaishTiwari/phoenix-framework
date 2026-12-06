
package com.phoenix.core.resilience.circuitbreaker;

import java.time.Duration;
import java.util.Objects;

public record CircuitBreakerConfiguration(
        int failureThreshold,
        Duration openDuration) {

    public CircuitBreakerConfiguration {

        if (failureThreshold < 1) {
            throw new IllegalArgumentException(
                    "Failure threshold must be at least one"
            );
        }

        Objects.requireNonNull(
                openDuration,
                "Open duration must not be null"
        );

        if (openDuration.isZero()
                || openDuration.isNegative()) {

            throw new IllegalArgumentException(
                    "Open duration must be positive"
            );
        }

        try {

            openDuration.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "Open duration exceeds supported range",
                    exception
            );
        }
    }
}
