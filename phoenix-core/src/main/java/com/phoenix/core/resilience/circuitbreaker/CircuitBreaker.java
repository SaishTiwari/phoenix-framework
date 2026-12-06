
package com.phoenix.core.resilience.circuitbreaker;

import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

public class CircuitBreaker {

    private final CircuitBreakerConfiguration configuration;

    private final LongSupplier nanoClock;

    private final long openDurationNanos;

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

        this.configuration = Objects.requireNonNull(
                configuration,
                "Configuration must not be null"
        );

        this.nanoClock = Objects.requireNonNull(
                nanoClock,
                "Clock must not be null"
        );

        this.openDurationNanos =
                configuration.openDuration().toNanos();
    }

    public synchronized Optional<Permission> tryAcquirePermission() {

        if (state == CircuitBreakerState.OPEN) {

            long elapsed =
                    nanoClock.getAsLong() - openedAtNanos;

            if (elapsed < openDurationNanos) {
                return Optional.empty();
            }

            transitionToHalfOpen();
        }

        if (state == CircuitBreakerState.HALF_OPEN) {

            if (trialInProgress) {
                return Optional.empty();
            }

            trialInProgress = true;
        }

        return Optional.of(
                new Permission(this, generation)
        );
    }

    public synchronized void recordSuccess(
            Permission permission) {

        if (!consumePermission(permission)) {
            return;
        }

        if (state == CircuitBreakerState.HALF_OPEN) {

            transitionToClosed();

        } else if (state == CircuitBreakerState.CLOSED) {

            consecutiveFailures = 0;
        }
    }

    public synchronized void recordFailure(
            Permission permission) {

        if (!consumePermission(permission)) {
            return;
        }

        if (state == CircuitBreakerState.HALF_OPEN) {

            transitionToOpen();

        } else if (state == CircuitBreakerState.CLOSED) {

            consecutiveFailures++;

            if (consecutiveFailures
                    >= configuration.failureThreshold()) {

                transitionToOpen();
            }
        }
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

    private void transitionToOpen() {

        state = CircuitBreakerState.OPEN;

        openedAtNanos = nanoClock.getAsLong();

        trialInProgress = false;

        generation++;
    }

    private void transitionToHalfOpen() {

        state = CircuitBreakerState.HALF_OPEN;

        trialInProgress = false;

        generation++;
    }

    private void transitionToClosed() {

        state = CircuitBreakerState.CLOSED;

        consecutiveFailures = 0;

        trialInProgress = false;

        generation++;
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
