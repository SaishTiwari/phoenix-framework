
package com.phoenix.core.failure;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.registry.ServiceRegistry;

import java.util.Map;
import java.util.Objects;

public class FailureDetector {

    private final ServiceRegistry serviceRegistry;

    private final HeartbeatMonitor heartbeatMonitor;

    private final FailureClassifier failureClassifier;

    private final EventPublisher eventPublisher;

    public FailureDetector(
            ServiceRegistry serviceRegistry,
            HeartbeatMonitor heartbeatMonitor) {

        this(
                serviceRegistry,
                heartbeatMonitor,
                EventPublisher.noOp()
        );
    }

    public FailureDetector(
            ServiceRegistry serviceRegistry,
            HeartbeatMonitor heartbeatMonitor,
            EventPublisher eventPublisher) {

        this.serviceRegistry = Objects.requireNonNull(
                serviceRegistry,
                "Service registry must not be null"
        );

        this.heartbeatMonitor = Objects.requireNonNull(
                heartbeatMonitor,
                "Heartbeat monitor must not be null"
        );

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );

        this.failureClassifier = new FailureClassifier();
    }

    public FailureEvent detectHeartbeatFailure(
            String serviceId) {

        if (serviceRegistry.findById(serviceId) == null) {

            return null;
        }

        if (!heartbeatMonitor.hasTimedOut(serviceId)) {

            return null;
        }

        FailureEvidence evidence =
                FailureEvidence.HEARTBEAT_TIMEOUT;

        String reason = "Heartbeat timeout exceeded";

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.WARN,
                        serviceId,
                        reason,
                        Map.of(
                                "evidence",
                                evidence.name(),

                                "reason",
                                reason
                        )
                )
        );

        FailureType failureType =
                failureClassifier.classify(evidence);

        FailureEvent failureEvent = new FailureEvent(
                serviceId,
                failureType,
                reason
        );

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FAILURE_CLASSIFIED,
                        EventSeverity.INFO,
                        serviceId,
                        "Service failure classified",
                        Map.of(
                                "evidence",
                                evidence.name(),

                                "failureType",
                                failureType.name(),

                                "reason",
                                reason
                        )
                )
        );

        return failureEvent;
    }
}
