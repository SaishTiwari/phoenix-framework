
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryAction;
import com.phoenix.core.config.RecoveryPolicy;
import com.phoenix.core.config.ServiceRecoveryPolicies;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import java.util.Objects;
import java.util.function.Predicate;

public final class RecoverySuppressionPolicy
        implements Predicate<FailureEvent> {

    private final RecoveryPolicy recoveryPolicy;

    private final ServiceRecoveryPolicies servicePolicies;

    private final InMemoryServiceRerouter serviceRerouter;

    public RecoverySuppressionPolicy(
            RecoveryPolicy recoveryPolicy,
            ServiceRecoveryPolicies servicePolicies,
            InMemoryServiceRerouter serviceRerouter) {

        this.recoveryPolicy =
                Objects.requireNonNull(recoveryPolicy);

        this.servicePolicies =
                Objects.requireNonNull(servicePolicies);

        this.serviceRerouter =
                Objects.requireNonNull(serviceRerouter);
    }

    @Override
    public boolean test(FailureEvent failureEvent) {

        Objects.requireNonNull(failureEvent);

        RecoveryAction action =
                servicePolicies.resolveAction(
                        failureEvent.getServiceId(),
                        failureEvent.getFailureType(),
                        recoveryPolicy
                );

        if (action != RecoveryAction.REROUTE) {

            return false;
        }

        return serviceRerouter.resolveAlternative(
                failureEvent.getServiceId()
        ).isPresent();
    }
}
