
package com.phoenix.core.resilience.circuitbreaker;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

public class CircuitBreaker {

    private final CircuitBreakerConfiguration configuration;

    private final LongSupplier nanoClock;

    private final long openDurationNanos;

    private final String serviceId;

    private final EventPublisher eventPublisher;

    private CircuitBreakerState state =
            CircuitBreakerState.CLOSED;

    private int consecutiveFailures;

    private long openedAtNanos;

    private long generation;

    private boolean trialInProgress;

    public CircuitBreaker(
            CircuitBreakerConfiguration configuration) {

        this(configuration, System::nanoTime);
    }

    public CircuitBreaker(
            CircuitBreakerConfiguration configuration,
            LongSupplier nanoClock) {

        this(
                configuration,
                nanoClock,
                "standalone-circuit-breaker",
                EventPublisher.noOp()
        );
    }

    public CircuitBreaker(
            CircuitBreakerConfiguration configuration,
            String serviceId,
            EventPublisher eventPublisher) {

        this(
                configuration,
                System::nanoTime,
                serviceId,
                eventPublisher
        );
    }

    public CircuitBreaker(
            CircuitBreakerConfiguration configuration,
            LongSupplier nanoClock,
            String serviceId,
            EventPublisher eventPublisher) {

        this.configuration = Objects.requireNonNull(
                configuration,
                "Configuration must not be null"
        );

        this.nanoClock = Objects.requireNonNull(
                nanoClock,
                "Clock must not be null"
        );

        this.serviceId = Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );

        this.openDurationNanos =
                configuration.openDuration().toNanos();
    }

    public Optional<Permission> tryAcquirePermission() {

        PhoenixEvent event = null;

        Optional<Permission> result;

        synchronized (this) {

            if (state == CircuitBreakerState.OPEN) {

                long elapsed =
                        nanoClock.getAsLong() - openedAtNanos;

                if (elapsed >= openDurationNanos) {

                    event = transitionToHalfOpen();
                }
            }

            if (state == CircuitBreakerState.OPEN
                    || (state == CircuitBreakerState.HALF_OPEN
                    && trialInProgress)) {

                event = createRejectionEvent();

                result = Optional.empty();

            } else {

                if (state == CircuitBreakerState.HALF_OPEN) {

                    trialInProgress = true;
                }

                result = Optional.of(
                        new Permission(this, generation)
                );
            }
        }

        publishSafely(event);

        return result;
    }

    public void recordSuccess(Permission permission) {

        PhoenixEvent event = null;

        synchronized (this) {

            if (!consumePermission(permission)) {

                return;
            }

            if (state == CircuitBreakerState.HALF_OPEN) {

                event = transitionToClosed();

            } else if (state == CircuitBreakerState.CLOSED) {

                consecutiveFailures = 0;
            }
        }

        publishSafely(event);
    }

    public void recordFailure(Permission permission) {

        PhoenixEvent event = null;

        synchronized (this) {

            if (!consumePermission(permission)) {

                return;
            }

            if (state == CircuitBreakerState.HALF_OPEN) {

                event = transitionToOpen();

            } else if (state == CircuitBreakerState.CLOSED) {

                consecutiveFailures++;

                if (consecutiveFailures
                        >= configuration.failureThreshold()) {

                    event = transitionToOpen();
                }
            }
        }

        publishSafely(event);
    }

    public synchronized void releasePermission(
            Permission permission) {

        if (!consumePermission(permission)) {

            return;
        }

        if (state == CircuitBreakerState.HALF_OPEN) {

            trialInProgress = false;
        }
    }

    private boolean consumePermission(
            Permission permission) {

        Objects.requireNonNull(
                permission,
                "Permission must not be null"
        );

        if (permission.owner != this) {

            throw new IllegalArgumentException(
                    "Permission belongs to another circuit breaker"
            );
        }

        if (permission.completed) {

            return false;
        }

        permission.completed = true;

        return permission.generation == generation;
    }

    private PhoenixEvent transitionToOpen() {

        CircuitBreakerState previousState = state;

        state = CircuitBreakerState.OPEN;

        openedAtNanos = nanoClock.getAsLong();

        trialInProgress = false;

        generation++;

        return createTransitionEvent(
                PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                EventSeverity.WARN,
                previousState,
                "Circuit breaker opened"
        );
    }

    private PhoenixEvent transitionToHalfOpen() {

        CircuitBreakerState previousState = state;

        state = CircuitBreakerState.HALF_OPEN;

        trialInProgress = false;

        generation++;

        return createTransitionEvent(
                PhoenixEventType.CIRCUIT_BREAKER_HALF_OPENED,
                EventSeverity.INFO,
                previousState,
                "Circuit breaker entered half-open state"
        );
    }

    private PhoenixEvent transitionToClosed() {

        CircuitBreakerState previousState = state;

        state = CircuitBreakerState.CLOSED;

        consecutiveFailures = 0;

        trialInProgress = false;

        generation++;

        return createTransitionEvent(
                PhoenixEventType.CIRCUIT_BREAKER_CLOSED,
                EventSeverity.INFO,
                previousState,
                "Circuit breaker closed"
        );
    }

    private PhoenixEvent createTransitionEvent(
            PhoenixEventType type,
            EventSeverity severity,
            CircuitBreakerState previousState,
            String message) {

        return PhoenixEvent.create(
                type,
                severity,
                serviceId,
                message,
                Map.of(
                        "previousState",
                        previousState.name(),

                        "currentState",
                        state.name(),

                        "generation",
                        String.valueOf(generation),

                        "consecutiveFailures",
                        String.valueOf(consecutiveFailures),

                        "failureThreshold",
                        String.valueOf(
                                configuration.failureThreshold()
                        ),

                        "openDurationNanos",
                        String.valueOf(openDurationNanos)
                )
        );
    }

    private PhoenixEvent createRejectionEvent() {

        return PhoenixEvent.create(
                PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED,
                EventSeverity.WARN,
                serviceId,
                "Request rejected by circuit breaker",
                Map.of(
                        "state", state.name(),

                        "generation",
                        String.valueOf(generation),

                        "reason",
                        state == CircuitBreakerState.OPEN
                                ? "COOLDOWN_ACTIVE"
                                : "TRIAL_IN_PROGRESS"
                )
        );
    }

    private void publishSafely(PhoenixEvent event) {

        if (event == null) {

            return;
        }

        try {

            eventPublisher.publish(event);

        } catch (RuntimeException exception) {

            // Diagnostic failures must not compromise
            // circuit breaker state or permission handling.
        }
    }

    public synchronized CircuitBreakerState getState() {

        return state;
    }

    public synchronized int getConsecutiveFailures() {

        return consecutiveFailures;
    }

    public CircuitBreakerConfiguration getConfiguration() {

        return configuration;
    }

    public static final class Permission {

        private final CircuitBreaker owner;

        private final long generation;

        private boolean completed;

        private Permission(
                CircuitBreaker owner,
                long generation) {

            this.owner = owner;

            this.generation = generation;
        }
    }
}
