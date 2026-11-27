
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.ServiceRerouter;

import java.util.Objects;
import java.util.Optional;

public class ReroutingRecoveryStrategy
        implements RecoveryStrategy {

    private final HealthyInstanceSelector instanceSelector;

    private final ServiceRerouter serviceRerouter;

    public ReroutingRecoveryStrategy(
            HealthyInstanceSelector instanceSelector,
            ServiceRerouter serviceRerouter) {

        this.instanceSelector = Objects.requireNonNull(
                instanceSelector,
                "Instance selector must not be null"
        );

        this.serviceRerouter = Objects.requireNonNull(
                serviceRerouter,
                "Service rerouter must not be null"
        );
    }

    @Override
    public RecoveryResult recover(
            FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        String failedServiceId =
                failureEvent.getServiceId();

        Optional<ServiceInstance> alternative =
                instanceSelector.selectAlternative(
                        failedServiceId
                );

        if (alternative.isEmpty()) {

            return new RecoveryResult(
                    failedServiceId,
                    RecoveryStatus.FAILED,
                    "No healthy alternative service instance found"
            );
        }

        ServiceInstance alternativeService =
                alternative.get();

        boolean rerouted = serviceRerouter.reroute(
                failedServiceId,
                alternativeService
        );

        if (!rerouted) {

            return new RecoveryResult(
                    failedServiceId,
                    RecoveryStatus.FAILED,
                    "Service rerouting request failed"
            );
        }

        return new RecoveryResult(
                failedServiceId,
                RecoveryStatus.SUCCEEDED,
                "Service rerouted to "
                        + alternativeService.getServiceId()
        );
    }
}
