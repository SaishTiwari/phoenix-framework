
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.registry.ServiceInformation;

import java.io.PrintStream;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class DemoDiagnostics {

    private static final Set<PhoenixEventType> RECOVERY_EVENT_TYPES =
            Set.of(
                    PhoenixEventType.FAILURE_DETECTED,
                    PhoenixEventType.FAILURE_CLASSIFIED,
                    PhoenixEventType.RECOVERY_STARTED,
                    PhoenixEventType.RECOVERY_SUCCEEDED,
                    PhoenixEventType.RECOVERY_FAILED,
                    PhoenixEventType.RECOVERY_PENDING_VERIFICATION,
                    PhoenixEventType.SERVICE_RESTARTED,
                    PhoenixEventType.SERVICE_ISOLATED,
                    PhoenixEventType.SERVICE_REROUTED
            );

    private final PhoenixFramework framework;
    private final PrintStream output;

    public DemoDiagnostics(PhoenixFramework framework) {

        this(framework, System.out);
    }

    public DemoDiagnostics(
            PhoenixFramework framework,
            PrintStream output) {

        this.framework = Objects.requireNonNull(framework);
        this.output = Objects.requireNonNull(output);
    }

    public void printSnapshot() {

        output.println();
        output.println("========================================");
        output.println("PHOENIX DIAGNOSTICS");
        output.println("Timestamp: " + Instant.now());
        output.println("========================================");

        printFrameworkStatus();
        printServiceStatus();
        printMonitoringStatistics();
        printRecoveryStatistics();
        printCircuitBreakerStates();
        printRecentEvents(10);
    }

    public void printFrameworkStatus() {

        output.println();
        output.println("FRAMEWORK STATUS");

        output.println(
                "Running: " + framework.isRunning()
        );

        output.println(
                "Registered services: "
                        + framework.getRegisteredServiceCount()
        );

        output.println(
                "Active recoveries: "
                        + framework.getActiveRecoveryCount()
        );

        output.println(
                "Suppressed recoveries: "
                        + framework.getSuppressedRecoveryCount()
        );

        output.println(
                "Stored events: "
                        + framework.getEventTimeline().size()
        );

        output.println(
                "Evicted events: "
                        + framework.getEvictedEventCount()
        );
    }

    public void printServiceStatus() {

        output.println();
        output.println("SERVICE STATUS");

        output.printf(
                Locale.ROOT,
                "%-16s %-12s %-8s %-14s %-10s %-10s%n",
                "Service",
                "Name",
                "Port",
                "Status",
                "Managed",
                "Running"
        );

        for (ServiceInformation service :
                framework.getRegisteredServices()) {

            output.printf(
                    Locale.ROOT,
                    "%-16s %-12s %-8d %-14s %-10s %-10s%n",
                    service.serviceId(),
                    service.serviceName(),
                    service.port(),
                    service.status(),
                    service.managed(),
                    service.processRunning()
            );

            framework.resolveAlternative(service.serviceId())
                    .ifPresent(alternative ->
                            output.println(
                                    "  Alternative: "
                                            + alternative.serviceId()
                            )
                    );
        }
    }

    public void printMonitoringStatistics() {

        var statistics =
                framework.getMonitoringStatistics();

        output.println();
        output.println("MONITORING STATISTICS");

        output.println(
                "Completed cycles: "
                        + statistics.completedCycles()
        );

        output.println(
                "Processed services: "
                        + statistics.processedServices()
        );

        output.println(
                "Detected failures: "
                        + statistics.detectedFailures()
        );

        output.println(
                "Processing errors: "
                        + statistics.processingErrors()
        );

        output.println(
                "Skipped cycles: "
                        + statistics.skippedCycles()
        );

        output.println(
                "Cycle in progress: "
                        + statistics.cycleInProgress()
        );

        output.printf(
                Locale.ROOT,
                "Average services per cycle: %.2f%n",
                statistics.averageServicesPerCompletedCycle()
        );
    }

    public void printRecoveryStatistics() {

        output.println();
        output.println("RECOVERY STATISTICS");

        for (ServiceInformation service :
                framework.getRegisteredServices()) {

            String serviceId = service.serviceId();

            var statistics =
                    framework.getRecoveryStatistics(serviceId);

            output.println();
            output.println("Service: " + serviceId);

            output.println(
                    "Total attempts: "
                            + statistics.totalAttempts()
            );

            output.println(
                    "Successful attempts: "
                            + statistics.successfulAttempts()
            );

            output.println(
                    "Failed attempts: "
                            + statistics.failedAttempts()
            );

            output.println(
                    "Pending verification: "
                            + statistics.pendingVerificationAttempts()
            );

            output.println(
                    "Cooldown rejections: "
                            + statistics.cooldownRejections()
            );

            output.println(
                    "Duplicate rejections: "
                            + statistics.duplicateRejections()
            );

            output.println(
                    "Recovery in progress: "
                            + framework.isRecoveryInProgress(serviceId)
            );

            output.println(
                    "Recovery cooldown: "
                            + framework.isRecoveryInCooldown(serviceId)
            );

            if (statistics.totalAttempts() > 0) {

                output.printf(
                        Locale.ROOT,
                        "Recovery success rate: %.2f%%%n",
                        statistics.successRate() * 100.0
                );

            } else {

                output.println(
                        "Recovery success rate: N/A"
                );
            }
        }
    }

    public void printCircuitBreakerStates() {

        output.println();
        output.println("CIRCUIT BREAKER STATES");

        for (ServiceInformation service :
                framework.getRegisteredServices()) {

            String serviceId = service.serviceId();

            String state = framework
                    .getCircuitBreakerState(serviceId)
                    .map(Enum::name)
                    .orElse("NOT_INITIALIZED");

            output.printf(
                    Locale.ROOT,
                    "%-16s State: %-18s Consecutive failures: %d%n",
                    serviceId,
                    state,
                    framework.getConsecutiveFailures(serviceId)
            );
        }
    }

    public void printRecentEvents(int limit) {

        if (limit <= 0) {

            throw new IllegalArgumentException(
                    "Event limit must be positive"
            );
        }

        output.println();
        output.println("RECENT EVENTS");

        List<PhoenixEvent> events =
                framework.getEventTimeline()
                        .getLatestEvents(limit);

        printEvents(
                events,
                "No events recorded."
        );
    }

    public void printServiceTimeline(String serviceId) {

        validateIdentifier(serviceId, "Service ID");

        output.println();
        output.println(
                "SERVICE TIMELINE: " + serviceId
        );

        List<PhoenixEvent> events =
                framework.getEventTimeline()
                        .getServiceTimeline(serviceId);

        printEvents(
                events,
                "No events recorded for service: " + serviceId
        );
    }

    public void printRecoveryTimeline(String serviceId) {

        validateIdentifier(serviceId, "Service ID");

        output.println();
        output.println(
                "RECOVERY TIMELINE: " + serviceId
        );

        List<PhoenixEvent> events =
                framework.getEventTimeline()
                        .getServiceTimeline(serviceId)
                        .stream()
                        .filter(event ->
                                RECOVERY_EVENT_TYPES.contains(
                                        event.type()
                                )
                        )
                        .toList();

        printEvents(
                events,
                "No recovery events recorded for service: "
                        + serviceId
        );
    }

    public void printRecoveryOperationTimeline(
            String recoveryId) {

        validateIdentifier(recoveryId, "Recovery ID");

        output.println();
        output.println(
                "RECOVERY OPERATION TIMELINE: " + recoveryId
        );

        List<PhoenixEvent> events =
                framework.getEventTimeline()
                        .getRecoveryTimeline(recoveryId);

        printEvents(
                events,
                "No events recorded for recovery operation: "
                        + recoveryId
        );
    }

    private void printEvents(
            List<PhoenixEvent> events,
            String emptyMessage) {

        if (events.isEmpty()) {

            output.println(emptyMessage);

            return;
        }

        for (PhoenixEvent event : events) {

            printEvent(event);
        }
    }

    private void printEvent(PhoenixEvent event) {

        output.printf(
                Locale.ROOT,
                "%s [%s] [%s] [%s] %s%n",
                event.timestamp(),
                event.severity(),
                event.type(),
                event.serviceId(),
                event.message()
        );

        if (!event.metadata().isEmpty()) {

            output.println(
                    "  Metadata: " + event.metadata()
            );
        }
    }

    private void validateIdentifier(
            String identifier,
            String name) {

        Objects.requireNonNull(
                identifier,
                name + " must not be null"
        );

        if (identifier.isBlank()) {

            throw new IllegalArgumentException(
                    name + " must not be blank"
            );
        }
    }
}
