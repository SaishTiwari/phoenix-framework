
package com.phoenix.core.recovery;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class RecoveryEngine {

    private final Map<FailureType, RecoveryStrategy> strategies =
            new ConcurrentHashMap<>();

    private final EventPublisher eventPublisher;

    public RecoveryEngine() {

        this(EventPublisher.noOp());
    }

    public RecoveryEngine(EventPublisher eventPublisher) {

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    public void registerStrategy(
            FailureType failureType,
            RecoveryStrategy strategy) {

        strategies.put(
                Objects.requireNonNull(
                        failureType,
                        "Failure type must not be null"
                ),
                Objects.requireNonNull(
                        strategy,
                        "Recovery strategy must not be null"
                )
        );
    }

    public RecoveryResult recover(FailureEvent failureEvent) {

        Objects.requireNonNull(
                failureEvent,
                "Failure event must not be null"
        );

        String recoveryId = UUID.randomUUID().toString();

        String serviceId = failureEvent.getServiceId();

        FailureType failureType =
                failureEvent.getFailureType();

        RecoveryStrategy strategy =
                strategies.get(failureType);

        String strategyName = strategy == null
                ? "UNREGISTERED"
                : strategy.getClass().getName();

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.RECOVERY_STARTED,
                        EventSeverity.INFO,
                        serviceId,
                        "Recovery operation started",
                        Map.of(
                                "recoveryId", recoveryId,
                                "failureType", failureType.name(),
                                "strategy", strategyName
                        )
                )
        );

        long startedAt = System.nanoTime();

        RecoveryResult result;

        try {

            if (strategy == null) {

                result = new RecoveryResult(
                        serviceId,
                        false,
                        "No recovery strategy registered for failure type: "
                                + failureType
                );

            } else {

                result = Objects.requireNonNull(
                        strategy.recover(failureEvent),
                        "Recovery strategy returned null"
                );
            }

        } catch (RuntimeException exception) {

            long durationNanos =
                    System.nanoTime() - startedAt;

            eventPublisher.publish(
                    PhoenixEvent.create(
                            PhoenixEventType.RECOVERY_FAILED,
                            EventSeverity.ERROR,
                            serviceId,
                            "Recovery strategy threw an exception",
                            Map.of(
                                    "recoveryId", recoveryId,
                                    "failureType", failureType.name(),
                                    "strategy", strategyName,
                                    "exceptionType",
                                    exception.getClass().getName(),
                                    "status", RecoveryStatus.FAILED.name(),
                                    "durationNanos",
                                    String.valueOf(durationNanos),
                                    "durationMillis",
                                    String.valueOf(
                                            TimeUnit.NANOSECONDS.toMillis(
                                                    durationNanos
                                            )
                                    )
                            )
                    )
            );

            throw exception;
        }

        long durationNanos =
                System.nanoTime() - startedAt;

        publishRecoveryOutcome(
                failureEvent,
                result,
                recoveryId,
                strategyName,
                durationNanos
        );

        return result;
    }

    private void publishRecoveryOutcome(
            FailureEvent failureEvent,
            RecoveryResult result,
            String recoveryId,
            String strategyName,
            long durationNanos) {

        PhoenixEventType eventType = switch (result.status()) {

            case SUCCEEDED ->
                    PhoenixEventType.RECOVERY_SUCCEEDED;

            case FAILED ->
                    PhoenixEventType.RECOVERY_FAILED;

            case PENDING_VERIFICATION ->
                    PhoenixEventType.RECOVERY_PENDING_VERIFICATION;
        };

        EventSeverity severity = switch (result.status()) {

            case SUCCEEDED -> EventSeverity.INFO;

            case FAILED -> EventSeverity.ERROR;

            case PENDING_VERIFICATION -> EventSeverity.WARN;
        };

        eventPublisher.publish(
                PhoenixEvent.create(
                        eventType,
                        severity,
                        failureEvent.getServiceId(),
                        result.message(),
                        Map.of(
                                "recoveryId", recoveryId,
                                "failureType",
                                failureEvent.getFailureType().name(),
                                "strategy", strategyName,
                                "status", result.status().name(),
                                "durationNanos",
                                String.valueOf(durationNanos),
                                "durationMillis",
                                String.valueOf(
                                        TimeUnit.NANOSECONDS.toMillis(
                                                durationNanos
                                        )
                                )
                        )
                )
        );
    }
}
