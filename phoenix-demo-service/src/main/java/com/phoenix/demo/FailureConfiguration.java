package com.phoenix.demo;

import java.util.Objects;

public record FailureConfiguration(
        FailureMode mode,
        long delayMillis) {

    public FailureConfiguration {

        Objects.requireNonNull(mode);

        if (delayMillis < 0 || delayMillis > 30_000) {
            throw new IllegalArgumentException(
                    "Delay must be between 0 and 30000 ms"
            );
        }

        if (mode == FailureMode.LATENCY
                && delayMillis == 0) {

            throw new IllegalArgumentException(
                    "Latency mode requires a positive delay"
            );
        }

        if (mode != FailureMode.LATENCY
                && delayMillis != 0) {

            throw new IllegalArgumentException(
                    "Delay is only supported in latency mode"
            );
        }
    }

    public static FailureConfiguration normal() {

        return new FailureConfiguration(
                FailureMode.NORMAL,
                0
        );
    }
}