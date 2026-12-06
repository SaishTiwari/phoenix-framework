
package com.phoenix.core.recovery;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.ServiceRerouter;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public class ReroutingRecoveryStrategy
        implements RecoveryStrategy {

    private final HealthyInstanceSelector instanceSelector;

    private final ServiceRerouter serviceRerouter;

    private final EventPublisher eventPublisher;

    public ReroutingRecoveryStrategy(
            HealthyInstanceSelector instanceSelector,
            ServiceRerouter serviceRerouter) {

        this(
                instanceSelector,
                serviceRerouter,
                EventPublisher.noOp()
        );
    }

    public ReroutingRecoveryStrategy(
            HealthyInstanceSelector instanceSelector,
            ServiceRerouter serviceRerouter,
            EventPublisher eventPublisher) {

        this.instanceSelector = Objects.requireNonNull(
                instanceSelector,
                "Instance selector must not be null"
        );

        this.serviceRerouter = Objects.requireNonNull(
                serviceRerouter,
                "Service rerouter must not be null"
        );

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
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

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.SERVICE_REROUTED,
                        EventSeverity.INFO,
                        failedServiceId,
                        "Service rerouted to "
                                + alternativeService.getServiceId(),
                        Map.of(
                                "strategy", "REROUTE",
                                "alternativeServiceId",
                                alternativeService.getServiceId(),
                                "alternativeHost",
                                alternativeService.getHost(),
                                "alternativePort",
                                String.valueOf(
                                        alternativeService.getPort()
                                )
                        )
                )
        );

        return new RecoveryResult(
                failedServiceId,
                RecoveryStatus.SUCCEEDED,
                "Service rerouted to "
                        + alternativeService.getServiceId()
        );
    }
}
