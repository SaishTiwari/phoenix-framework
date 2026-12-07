
package com.phoenix.core.failure;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class AutomatedFailureDetector {

    private final ServiceRegistry registry;
    private final HeartbeatMonitor heartbeatMonitor;
    private final ActiveHealthChecker healthChecker;
    private final EventPublisher eventPublisher;
    private final FailureClassifier classifier;

    public AutomatedFailureDetector(
            ServiceRegistry registry,
            HeartbeatMonitor heartbeatMonitor,
            ActiveHealthChecker healthChecker) {

        this(
                registry,
                heartbeatMonitor,
                healthChecker,
                EventPublisher.noOp()
        );
    }

    public AutomatedFailureDetector(
            ServiceRegistry registry,
            HeartbeatMonitor heartbeatMonitor,
            ActiveHealthChecker healthChecker,
            EventPublisher eventPublisher) {

        this.registry = Objects.requireNonNull(registry);

        this.heartbeatMonitor =
                Objects.requireNonNull(heartbeatMonitor);

        this.healthChecker =
                Objects.requireNonNull(healthChecker);

        this.eventPublisher =
                Objects.requireNonNull(eventPublisher);

        this.classifier = new FailureClassifier();
    }

    public Optional<FailureEvent> detect(String serviceId) {

        Objects.requireNonNull(serviceId);

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        if (Thread.currentThread().isInterrupted()) {

            return Optional.empty();
        }

        ServiceInstance service =
                registry.findById(serviceId);

        if (service == null
                || service.getStatus() == ServiceStatus.ISOLATED) {

            return Optional.empty();
        }

        boolean healthy =
                healthChecker.probeHealth(serviceId);

        if (Thread.currentThread().isInterrupted()) {

            return Optional.empty();
        }

        if (registry.findById(serviceId) != service
                || service.getStatus() == ServiceStatus.ISOLATED) {

            return Optional.empty();
        }

        if (healthy) {

            service.updateHealthStatus(
                    ServiceStatus.HEALTHY
            );

            return Optional.empty();
        }

        boolean heartbeatTimedOut =
                heartbeatMonitor.hasTimedOut(serviceId);

        if (!service.updateHealthStatus(
                ServiceStatus.UNHEALTHY)) {

            return Optional.empty();
        }

        FailureEvidence evidence =
                heartbeatTimedOut
                        ? FailureEvidence.HEARTBEAT_TIMEOUT
                        : FailureEvidence.CONNECTION_FAILURE;

        String reason =
                heartbeatTimedOut
                        ? "Heartbeat timeout confirmed by failed health probe"
                        : "Active health probe failed";

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.WARN,
                        serviceId,
                        reason,
                        Map.of(
                                "evidence", evidence.name(),
                                "heartbeatTimedOut",
                                Boolean.toString(heartbeatTimedOut),
                                "healthProbeSuccessful", "false"
                        )
                )
        );

        FailureType failureType =
                classifier.classify(evidence);

        FailureEvent failureEvent =
                new FailureEvent(
                        serviceId,
                        failureType,
                        reason
                );

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FAILURE_CLASSIFIED,
                        EventSeverity.INFO,
                        serviceId,
                        reason,
                        Map.of(
                                "evidence", evidence.name(),
                                "failureType", failureType.name()
                        )
                )
        );

        return Optional.of(failureEvent);
    }
}
