
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public class RecoveryEngine {

    private final Map<FailureType, RecoveryStrategy> strategies =
            new EnumMap<>(FailureType.class);

    public void registerStrategy(
            FailureType failureType,
            RecoveryStrategy strategy) {

        strategies.put(
                Objects.requireNonNull(failureType, "Failure type must not be null"),
                Objects.requireNonNull(strategy, "Recovery strategy must not be null")
        );
    }

    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(failureEvent, "Failure event must not be null");

        RecoveryStrategy strategy =
                strategies.get(failureEvent.getFailureType());

        if (strategy == null) {
            return new RecoveryResult(
                    failureEvent.getServiceId(),
                    false,
                    "No recovery strategy registered for failure type: "
                            + failureEvent.getFailureType()
            );
        }

        return strategy.recover(failureEvent);
    }
}
