
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryAction;
import com.phoenix.core.config.RecoveryPolicy;
import com.phoenix.core.config.ServiceRecoveryPolicies;
import com.phoenix.core.failure.FailureEvent;

import java.util.Map;
import java.util.Objects;

public final class PolicyDrivenRecoveryStrategy
        implements RecoveryStrategy {

    private final RecoveryPolicy policy;

    private final ServiceRecoveryPolicies servicePolicies;

    private final Map<RecoveryAction, RecoveryStrategy>
            strategies;

    public PolicyDrivenRecoveryStrategy(
            RecoveryPolicy policy,
            Map<RecoveryAction, RecoveryStrategy> strategies) {

        this(
                policy,
                ServiceRecoveryPolicies.empty(),
                strategies
        );
    }

    public PolicyDrivenRecoveryStrategy(
            RecoveryPolicy policy,
            ServiceRecoveryPolicies servicePolicies,
            Map<RecoveryAction, RecoveryStrategy> strategies) {

        this.policy = Objects.requireNonNull(
                policy,
                "Recovery policy must not be null"
        );

        this.servicePolicies = Objects.requireNonNull(
                servicePolicies,
                "Service recovery policies must not be null"
        );

        this.strategies = Map.copyOf(
                Objects.requireNonNull(
                        strategies,
                        "Recovery strategies must not be null"
                )
        );

        if (this.strategies.containsKey(RecoveryAction.NONE)) {

            throw new IllegalArgumentException(
                    "NONE must not have a recovery implementation"
            );
        }

        validateImplementations(policy);

        for (RecoveryPolicy servicePolicy
                : servicePolicies.overrides().values()) {

            validateImplementations(servicePolicy);
        }
    }

    private void validateImplementations(
            RecoveryPolicy recoveryPolicy) {

        for (RecoveryAction action
                : recoveryPolicy.actions().values()) {

            if (action != RecoveryAction.NONE
                    && !strategies.containsKey(action)) {

                throw new IllegalArgumentException(
                        "Missing recovery implementation for: " + action
                );
            }
        }
    }

    @Override
    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        RecoveryAction action =
                servicePolicies.resolveAction(
                        failureEvent.getServiceId(),
                        failureEvent.getFailureType(),
                        policy
                );

        if (action == RecoveryAction.NONE) {

            return new RecoveryResult(
                    failureEvent.getServiceId(),
                    RecoveryStatus.FAILED,
                    "Recovery disabled by policy for: "
                            + failureEvent.getFailureType()
            );
        }

        RecoveryStrategy strategy =
                strategies.get(action);

        return Objects.requireNonNull(
                strategy.recover(failureEvent),
                "Recovery strategy returned a null result"
        );
    }

    public RecoveryPolicy getPolicy() {

        return policy;
    }

    public ServiceRecoveryPolicies getServicePolicies() {

        return servicePolicies;
    }
}
