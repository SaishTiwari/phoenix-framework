
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;

public final class RecoveryTracker {

    private final long cooldownNanos;

    private final LongSupplier nanoClock;

    private final ConcurrentMap<String, ServiceHistory>
            histories = new ConcurrentHashMap<>();

    public RecoveryTracker(
            RecoveryConfiguration configuration) {

        this(configuration, System::nanoTime);
    }

    public RecoveryTracker(
            RecoveryConfiguration configuration,
            LongSupplier nanoClock) {

        Objects.requireNonNull(configuration);

        this.nanoClock =
                Objects.requireNonNull(nanoClock);

        this.cooldownNanos =
                configuration.cooldown().toNanos();
    }

    public boolean isInCooldown(String serviceId) {

        Objects.requireNonNull(serviceId);

        ServiceHistory history =
                histories.get(serviceId);

        if (history == null) {

            return false;
        }

        synchronized (history) {

            return history.hasCompletedAttempt
                    && nanoClock.getAsLong()
                    - history.lastCompletionNanos
                    < cooldownNanos;
        }
    }

    public void recordOutcome(
            String serviceId,
            RecoveryStatus status) {

        Objects.requireNonNull(status);

        ServiceHistory history =
                getHistory(serviceId);

        synchronized (history) {

            history.totalAttempts++;

            switch (status) {

                case SUCCEEDED -> {

                    history.successfulAttempts++;

                    history.consecutiveFailures = 0;
                }

                case FAILED -> {

                    history.failedAttempts++;

                    history.consecutiveFailures++;
                }

                case PENDING_VERIFICATION -> {

                    history.pendingVerificationAttempts++;
                }
            }

            history.lastCompletionNanos =
                    nanoClock.getAsLong();

            history.hasCompletedAttempt = true;
        }
    }

    public void recordCooldownRejection(
            String serviceId) {

        ServiceHistory history =
                getHistory(serviceId);

        synchronized (history) {

            history.cooldownRejections++;
        }
    }

    public void recordDuplicateRejection(
            String serviceId) {

        ServiceHistory history =
                getHistory(serviceId);

        synchronized (history) {

            history.duplicateRejections++;
        }
    }

    public RecoveryStatistics getStatistics(
            String serviceId) {

        Objects.requireNonNull(serviceId);

        ServiceHistory history =
                histories.get(serviceId);

        if (history == null) {

            return RecoveryStatistics.empty();
        }

        synchronized (history) {

            return new RecoveryStatistics(
                    history.totalAttempts,
                    history.successfulAttempts,
                    history.failedAttempts,
                    history.pendingVerificationAttempts,
                    history.consecutiveFailures,
                    history.cooldownRejections,
                    history.duplicateRejections
            );
        }
    }

    public int getTrackedServiceCount() {

        return histories.size();
    }

    private ServiceHistory getHistory(
            String serviceId) {

        Objects.requireNonNull(serviceId);

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        return histories.computeIfAbsent(
                serviceId,
                id -> new ServiceHistory()
        );
    }

    private static final class ServiceHistory {

        private long totalAttempts;

        private long successfulAttempts;

        private long failedAttempts;

        private long pendingVerificationAttempts;

        private long consecutiveFailures;

        private long cooldownRejections;

        private long duplicateRejections;

        private long lastCompletionNanos;

        private boolean hasCompletedAttempt;
    }
}
