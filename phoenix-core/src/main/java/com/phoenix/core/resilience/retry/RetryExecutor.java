
package com.phoenix.core.resilience.retry;

import com.phoenix.core.event.EventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

public class RetryExecutor {

    private final ExponentialBackoffPolicy policy;

    private final RetryDelay retryDelay;

    private final EventPublisher eventPublisher;

    public RetryExecutor(
            ExponentialBackoffPolicy policy) {

        this(policy, new ThreadRetryDelay());
    }

    public RetryExecutor(
            ExponentialBackoffPolicy policy,
            RetryDelay retryDelay) {

        this(
                policy,
                retryDelay,
                EventPublisher.noOp()
        );
    }

    public RetryExecutor(
            ExponentialBackoffPolicy policy,
            RetryDelay retryDelay,
            EventPublisher eventPublisher) {

        this.policy = Objects.requireNonNull(
                policy,
                "Backoff policy must not be null"
        );

        this.retryDelay = Objects.requireNonNull(
                retryDelay,
                "Retry delay must not be null"
        );

        this.eventPublisher = Objects.requireNonNull(
                eventPublisher,
                "Event publisher must not be null"
        );
    }

    public <T> T execute(
            Callable<T> operation,
            Predicate<Exception> retryCondition)
            throws Exception {

        return execute(
                "standalone-retry",
                operation,
                retryCondition
        );
    }

    public <T> T execute(
            String serviceId,
            Callable<T> operation,
            Predicate<Exception> retryCondition)
            throws Exception {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        Objects.requireNonNull(
                operation,
                "Operation must not be null"
        );

        Objects.requireNonNull(
                retryCondition,
                "Retry condition must not be null"
        );

        String executionId =
                UUID.randomUUID().toString();

        int attempt = 1;

        while (true) {

            checkInterruption();

            T result;

            try {

                result = operation.call();

                checkInterruption();

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                throw exception;

            } catch (Exception exception) {

                checkInterruption();

                if (attempt >= policy.maxAttempts()) {

                    publishSafely(
                            PhoenixEvent.create(
                                    PhoenixEventType.RETRY_EXHAUSTED,
                                    EventSeverity.ERROR,
                                    serviceId,
                                    "Maximum execution attempts reached",
                                    Map.of(
                                            "executionId",
                                            executionId,

                                            "attempts",
                                            String.valueOf(attempt),

                                            "maxAttempts",
                                            String.valueOf(
                                                    policy.maxAttempts()
                                            ),

                                            "exceptionType",
                                            exception.getClass().getName()
                                    )
                            )
                    );

                    throw exception;
                }

                if (!retryCondition.test(exception)) {

                    throw exception;
                }

                checkInterruption();

                Duration delay =
                        policy.calculateDelay(attempt);

                publishSafely(
                        PhoenixEvent.create(
                                PhoenixEventType.RETRY_SCHEDULED,
                                EventSeverity.DEBUG,
                                serviceId,
                                "Retry attempt scheduled",
                                Map.of(
                                        "executionId",
                                        executionId,

                                        "failedAttempt",
                                        String.valueOf(attempt),

                                        "nextAttempt",
                                        String.valueOf(attempt + 1),

                                        "delayMillis",
                                        String.valueOf(delay.toMillis()),

                                        "delayNanos",
                                        String.valueOf(delay.toNanos()),

                                        "exceptionType",
                                        exception.getClass().getName()
                                )
                        )
                );

                checkInterruption();

                try {

                    retryDelay.waitFor(delay);

                } catch (InterruptedException interrupted) {

                    Thread.currentThread().interrupt();

                    throw interrupted;
                }

                attempt++;

                continue;
            }

            if (attempt > 1) {

                publishSafely(
                        PhoenixEvent.create(
                                PhoenixEventType.RETRY_SUCCEEDED,
                                EventSeverity.INFO,
                                serviceId,
                                "Operation succeeded after retrying",
                                Map.of(
                                        "executionId",
                                        executionId,

                                        "attempts",
                                        String.valueOf(attempt),

                                        "retryCount",
                                        String.valueOf(attempt - 1)
                                )
                        )
                );
            }

            checkInterruption();

            return result;
        }
    }

    private void publishSafely(PhoenixEvent event) {

        try {

            eventPublisher.publish(event);

        } catch (RuntimeException exception) {

            // Diagnostic failures must not alter
            // the retry execution outcome.
        }
    }

    private void checkInterruption()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Retry execution interrupted"
            );
        }
    }

    public ExponentialBackoffPolicy getPolicy() {

        return policy;
    }
}
