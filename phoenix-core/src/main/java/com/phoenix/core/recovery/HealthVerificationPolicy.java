
package com.phoenix.core.recovery;

import java.time.Duration;
import java.util.Objects;

public record HealthVerificationPolicy(
        int maxAttempts,
        Duration retryDelay,
        Duration verificationTimeout
) {

    public HealthVerificationPolicy {

        if (maxAttempts < 1) {
            throw new IllegalArgumentException(
                    "Maximum attempts must be at least 1"
            );
        }

        Objects.requireNonNull(
                retryDelay,
                "Retry delay must not be null"
        );

        Objects.requireNonNull(
                verificationTimeout,
                "Verification timeout must not be null"
        );

        if (retryDelay.isNegative()) {
            throw new IllegalArgumentException(
                    "Retry delay must not be negative"
            );
        }

        if (verificationTimeout.isZero()
                || verificationTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Verification timeout must be greater than zero"
            );
        }
    }

    public HealthVerificationPolicy(
            int maxAttempts,
            Duration retryDelay
    ) {
        this(
                maxAttempts,
                retryDelay,
                Duration.ofSeconds(30)
        );
    }
}
