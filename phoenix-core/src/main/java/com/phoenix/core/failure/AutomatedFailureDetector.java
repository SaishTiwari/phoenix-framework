
package com.phoenix.core.failure;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.process.ManagedProcessRegistry;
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

    private final ManagedProcessRegistry processRegistry;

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
                new ManagedProcessRegistry(),
                EventPublisher.noOp()
        );
    }

    public AutomatedFailureDetector(
            ServiceRegistry registry,
            HeartbeatMonitor heartbeatMonitor,
            ActiveHealthChecker healthChecker,
            EventPublisher eventPublisher) {

        this(
                registry,
                heartbeatMonitor,
                healthChecker,
                new ManagedProcessRegistry(),
                eventPublisher
        );
    }

    public AutomatedFailureDetector(
            ServiceRegistry registry,
            HeartbeatMonitor heartbeatMonitor,
            ActiveHealthChecker healthChecker,
            ManagedProcessRegistry processRegistry,
            EventPublisher eventPublisher) {

        this.registry =
                Objects.requireNonNull(registry);

        this.heartbeatMonitor =
                Objects.requireNonNull(heartbeatMonitor);

        this.healthChecker =
                Objects.requireNonNull(healthChecker);

        this.processRegistry =
                Objects.requireNonNull(processRegistry);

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
                || service.getStatus()
                == ServiceStatus.ISOLATED) {

            return Optional.empty();
        }

        if (hasTerminatedProcess(serviceId)) {

            return reportFailure(
                    service,
                    FailureEvidence.PROCESS_TERMINATED,
                    "Managed service process has terminated",
                    Map.of(
                            "processTerminated", "true",
                            "healthProbePerformed", "false"
                    )
            );
        }

        boolean healthy =
                healthChecker.probeHealth(serviceId);

        if (!isEligible(service)) {

            return Optional.empty();
        }

        if (hasTerminatedProcess(serviceId)) {

            return reportFailure(
                    service,
                    FailureEvidence.PROCESS_TERMINATED,
                    "Managed service process terminated during health check",
                    Map.of(
                            "processTerminated", "true",
                            "healthProbePerformed", "true",
                            "healthProbeSuccessful",
                            Boolean.toString(healthy)
                    )
            );
        }

        if (healthy) {

            service.updateHealthStatus(
                    ServiceStatus.HEALTHY
            );

            return Optional.empty();
        }

        boolean heartbeatTimedOut =
                heartbeatMonitor.hasTimedOut(serviceId);

        FailureEvidence evidence =
                heartbeatTimedOut
                        ? FailureEvidence.HEARTBEAT_TIMEOUT
                        : FailureEvidence.CONNECTION_FAILURE;

        String reason =
                heartbeatTimedOut
                        ? "Heartbeat timeout confirmed by failed health probe"
                        : "Active health probe failed";

        return reportFailure(
                service,
                evidence,
                reason,
                Map.of(
                        "heartbeatTimedOut",
                        Boolean.toString(heartbeatTimedOut),
                        "healthProbeSuccessful", "false"
                )
        );
    }

    private boolean hasTerminatedProcess(
            String serviceId) {

        return processRegistry.findById(serviceId)
                .flatMap(managedProcess ->
                        managedProcess.getProcess()
                )
                .map(process -> !process.isAlive())
                .orElse(false);
    }

    private boolean isEligible(ServiceInstance service) {

        return !Thread.currentThread().isInterrupted()
                && registry.findById(
                service.getServiceId()
        ) == service
                && service.getStatus()
                != ServiceStatus.ISOLATED;
    }

    private Optional<FailureEvent> reportFailure(
            ServiceInstance service,
            FailureEvidence evidence,
            String reason,
            Map<String, String> observations) {

        if (!isEligible(service)) {

            return Optional.empty();
        }

        if (!service.updateHealthStatus(
                ServiceStatus.UNHEALTHY)) {

            return Optional.empty();
        }

        String serviceId = service.getServiceId();

        Map<String, String> metadata =
                new java.util.HashMap<>(observations);

        metadata.put(
                "evidence",
                evidence.name()
        );

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FAILURE_DETECTED,
                        EventSeverity.WARN,
                        serviceId,
                        reason,
                        metadata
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
