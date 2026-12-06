
package com.phoenix.core.config;

import java.time.Duration;
import java.util.Objects;

public final class ConfigurationValidator {

    private ConfigurationValidator() {
    }

    public static void validate(
            PhoenixConfiguration configuration) {

        Objects.requireNonNull(
                configuration,
                "Phoenix configuration must not be null"
        );

        validateVerificationTiming(configuration);
        validateDurationRanges(configuration);
    }

    private static void validateVerificationTiming(
            PhoenixConfiguration configuration) {

        Duration healthCheckTimeout =
                configuration.monitoring()
                        .healthCheckTimeout();

        Duration verificationTimeout =
                configuration.verification()
                        .verificationTimeout();

        Duration verificationDelay =
                configuration.verification()
                        .retryDelay();

        int maxAttempts =
                configuration.verification()
                        .maxAttempts();

        if (healthCheckTimeout.compareTo(
                verificationTimeout) > 0) {

            throw new IllegalArgumentException(
                    "Health check timeout must not exceed "
                            + "recovery verification timeout"
            );
        }

        if (maxAttempts > 1
                && verificationDelay.compareTo(
                verificationTimeout) >= 0) {

            throw new IllegalArgumentException(
                    "Verification retry delay must be shorter "
                            + "than the verification timeout"
            );
        }
    }

    private static void validateDurationRanges(
            PhoenixConfiguration configuration) {

        validateNanosecondRange(
                configuration.verification().retryDelay(),
                "Verification retry delay"
        );

        validateNanosecondRange(
                configuration.verification().verificationTimeout(),
                "Verification timeout"
        );
    }

    private static void validateNanosecondRange(
            Duration duration,
            String name) {

        try {

            duration.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    name + " exceeds supported duration range",
                    exception
            );
        }
    }
}
