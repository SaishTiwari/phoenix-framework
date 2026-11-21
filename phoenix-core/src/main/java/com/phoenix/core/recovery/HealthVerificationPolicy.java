
package com.phoenix.core.recovery;

import java.time.Duration;
import java.util.Objects;

public record HealthVerificationPolicy(
        int maxAttempts,
        Duration retryDelay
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

        if (retryDelay.isNegative()) {
            throw new IllegalArgumentException(
                    "Retry delay must not be negative"
            );
        }
    }
}
