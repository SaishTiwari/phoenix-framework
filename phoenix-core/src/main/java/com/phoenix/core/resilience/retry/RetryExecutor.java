
package com.phoenix.core.resilience.retry;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

public class RetryExecutor {

    private final ExponentialBackoffPolicy policy;

    private final RetryDelay retryDelay;

    public RetryExecutor(
            ExponentialBackoffPolicy policy) {

        this(policy, new ThreadRetryDelay());
    }

    public RetryExecutor(
            ExponentialBackoffPolicy policy,
            RetryDelay retryDelay) {

        this.policy = Objects.requireNonNull(
                policy,
                "Backoff policy must not be null"
        );

        this.retryDelay = Objects.requireNonNull(
                retryDelay,
                "Retry delay must not be null"
        );
    }

    public <T> T execute(
            Callable<T> operation,
            Predicate<Exception> retryCondition)
            throws Exception {

        Objects.requireNonNull(
                operation,
                "Operation must not be null"
        );

        Objects.requireNonNull(
                retryCondition,
                "Retry condition must not be null"
        );

        int attempt = 1;

        while (true) {

            checkInterruption();

            try {

                T result = operation.call();

                checkInterruption();

                return result;

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                throw exception;

            } catch (Exception exception) {

                checkInterruption();

                if (attempt >= policy.maxAttempts()) {
                    throw exception;
                }

                if (!retryCondition.test(exception)) {
                    throw exception;
                }

                checkInterruption();

                try {

                    retryDelay.waitFor(
                            policy.calculateDelay(attempt)
                    );

                } catch (InterruptedException interrupted) {

                    Thread.currentThread().interrupt();

                    throw interrupted;
                }

                attempt++;
            }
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
