
package com.phoenix.core.config;

public record LoggingConfiguration(
        int eventStoreCapacity) {

    public LoggingConfiguration {

        if (eventStoreCapacity < 1) {

            throw new IllegalArgumentException(
                    "Event store capacity must be positive"
            );
        }
    }

    public static LoggingConfiguration defaults() {

        return new LoggingConfiguration(10_000);
    }
}
