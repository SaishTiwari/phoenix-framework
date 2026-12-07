
package com.phoenix.core.config;

import java.time.Duration;
import java.util.Objects;

public record RecoveryConfiguration(
        Duration cooldown) {

    public RecoveryConfiguration {

        Objects.requireNonNull(
                cooldown,
                "Recovery cooldown must not be null"
        );

        if (cooldown.isNegative()) {

            throw new IllegalArgumentException(
                    "Recovery cooldown must not be negative"
            );
        }

        try {

            cooldown.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "Recovery cooldown exceeds supported range",
                    exception
            );
        }
    }

    public static RecoveryConfiguration defaults() {

        return new RecoveryConfiguration(
                Duration.ofSeconds(30)
        );
    }
}
