
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public record RecoveryPolicy(
        Map<FailureType, RecoveryAction> actions) {

    public RecoveryPolicy {

        Objects.requireNonNull(
                actions,
                "Recovery actions must not be null"
        );

        actions = Map.copyOf(actions);
    }

    public RecoveryAction getAction(FailureType failureType) {

        Objects.requireNonNull(
                failureType,
                "Failure type must not be null"
        );

        return actions.getOrDefault(
                failureType,
                RecoveryAction.NONE
        );
    }

    public static RecoveryPolicy defaults() {

        return new RecoveryPolicy(
                Map.of(
                        FailureType.CRASH,
                        RecoveryAction.RESTART,

                        FailureType.TIMEOUT,
                        RecoveryAction.ISOLATE,

                        FailureType.NETWORK,
                        RecoveryAction.REROUTE,

                        FailureType.DEPENDENCY,
                        RecoveryAction.ISOLATE,

                        FailureType.UNKNOWN,
                        RecoveryAction.NONE
                )
        );
    }

    public RecoveryPolicy withOverrides(
            Map<FailureType, RecoveryAction> overrides) {

        Objects.requireNonNull(
                overrides,
                "Recovery overrides must not be null"
        );

        Map<FailureType, RecoveryAction> merged =
                new EnumMap<>(FailureType.class);

        merged.putAll(actions);
        merged.putAll(overrides);

        return new RecoveryPolicy(merged);
    }
}
