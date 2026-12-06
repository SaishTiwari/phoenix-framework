
package com.phoenix.core.config;

import java.time.Duration;
import java.util.Objects;

public record MonitoringConfiguration(
        Duration heartbeatTimeout,
        Duration monitoringInterval,
        Duration healthCheckTimeout) {

    public MonitoringConfiguration {

        validateDuration(
                heartbeatTimeout,
                "Heartbeat timeout"
        );

        validateDuration(
                monitoringInterval,
                "Monitoring interval"
        );

        validateDuration(
                healthCheckTimeout,
                "Health check timeout"
        );

        if (heartbeatTimeout.toMillis() < 1) {

            throw new IllegalArgumentException(
                    "Heartbeat timeout must be at least one millisecond"
            );
        }

        if (monitoringInterval.compareTo(heartbeatTimeout) > 0) {

            throw new IllegalArgumentException(
                    "Monitoring interval must not exceed heartbeat timeout"
            );
        }
    }

    private static void validateDuration(
            Duration duration,
            String name) {

        Objects.requireNonNull(
                duration,
                name + " must not be null"
        );

        if (duration.isZero() || duration.isNegative()) {

            throw new IllegalArgumentException(
                    name + " must be positive"
            );
        }

        try {

            duration.toNanos();

        } catch (ArithmeticException exception) {

            throw new IllegalArgumentException(
                    name + " exceeds supported range",
                    exception
            );
        }
    }

    public static MonitoringConfiguration defaults() {

        return new MonitoringConfiguration(
                Duration.ofSeconds(15),
                Duration.ofSeconds(5),
                Duration.ofSeconds(2)
        );
    }
}
