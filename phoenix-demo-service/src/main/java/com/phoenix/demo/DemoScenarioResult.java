
package com.phoenix.demo;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

public record DemoScenarioResult(
        DemoScenario scenario,
        boolean successful,
        Instant startedAt,
        Duration duration,
        String message,
        Map<String, String> measurements) {

    public DemoScenarioResult {

        Objects.requireNonNull(scenario);
        Objects.requireNonNull(startedAt);
        Objects.requireNonNull(duration);
        Objects.requireNonNull(message);
        Objects.requireNonNull(measurements);

        if (duration.isNegative()) {
            throw new IllegalArgumentException(
                    "Scenario duration cannot be negative"
            );
        }

        measurements = Map.copyOf(measurements);
    }

    public long durationMillis() {
        return duration.toMillis();
    }
}
