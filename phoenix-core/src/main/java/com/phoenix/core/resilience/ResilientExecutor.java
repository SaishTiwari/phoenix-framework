
package com.phoenix.core.resilience;

import com.phoenix.core.resilience.circuitbreaker.CircuitBreaker;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerRegistry;
import com.phoenix.core.resilience.retry.RetryExecutor;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

public class ResilientExecutor {

    private final CircuitBreakerRegistry circuitBreakerRegistry;

    private final RetryExecutor retryExecutor;

    public ResilientExecutor(
            CircuitBreakerRegistry circuitBreakerRegistry,
            RetryExecutor retryExecutor) {

        this.circuitBreakerRegistry = Objects.requireNonNull(
                circuitBreakerRegistry,
                "Circuit breaker registry must not be null"
        );

        this.retryExecutor = Objects.requireNonNull(
                retryExecutor,
                "Retry executor must not be null"
        );
    }

    public <T> T execute(
            String serviceId,
            Callable<T> operation,
            Predicate<Exception> retryCondition,
            Predicate<Exception> failureCondition)
            throws Exception {

        Objects.requireNonNull(
                operation,
                "Operation must not be null"
        );

        Objects.requireNonNull(
                retryCondition,
                "Retry condition must not be null"
        );

        Objects.requireNonNull(
                failureCondition,
                "Failure condition must not be null"
        );

        CircuitBreaker breaker =
                circuitBreakerRegistry.getOrCreate(serviceId);

        return retryExecutor.execute(

                serviceId,

                () -> executeProtected(
                        serviceId,
                        breaker,
                        operation,
                        failureCondition
                ),

                exception ->
                        !(exception instanceof CircuitBreakerOpenException)
                                && retryCondition.test(exception)
        );
    }

    private <T> T executeProtected(
            String serviceId,
            CircuitBreaker breaker,
            Callable<T> operation,
            Predicate<Exception> failureCondition)
            throws Exception {

        checkInterruption();

        CircuitBreaker.Permission permission =
                breaker.tryAcquirePermission()
                        .orElseThrow(
                                () -> new CircuitBreakerOpenException(
                                        serviceId
                                )
                        );

        try {

            checkInterruption();

            T result = operation.call();

            checkInterruption();

            breaker.recordSuccess(permission);

            return result;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw exception;

        } catch (Exception exception) {

            checkInterruption();

            if (failureCondition.test(exception)) {

                breaker.recordFailure(permission);
            }

            throw exception;

        } finally {

            breaker.releasePermission(permission);
        }
    }

    private void checkInterruption()
            throws InterruptedException {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Resilient execution interrupted"
            );
        }
    }
}
