
package com.phoenix.core.config;

import com.phoenix.core.recovery.HealthVerificationPolicy;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;

import java.time.Duration;
import java.util.Objects;

public record PhoenixConfiguration(
        MonitoringConfiguration monitoring,
        HealthVerificationPolicy verification,
        CircuitBreakerConfiguration circuitBreaker,
        ExponentialBackoffPolicy retry,
        LoggingConfiguration logging,
        RecoveryPolicy recoveryPolicy,
        ServiceRecoveryPolicies serviceRecoveryPolicies) {

    public PhoenixConfiguration {

        Objects.requireNonNull(
                monitoring,
                "Monitoring configuration must not be null"
        );

        Objects.requireNonNull(
                verification,
                "Verification policy must not be null"
        );

        Objects.requireNonNull(
                circuitBreaker,
                "Circuit breaker configuration must not be null"
        );

        Objects.requireNonNull(
                retry,
                "Retry policy must not be null"
        );

        Objects.requireNonNull(
                logging,
                "Logging configuration must not be null"
        );

        Objects.requireNonNull(
                recoveryPolicy,
                "Recovery policy must not be null"
        );

        Objects.requireNonNull(
                serviceRecoveryPolicies,
                "Service recovery policies must not be null"
        );
    }

    public PhoenixConfiguration(
            MonitoringConfiguration monitoring,
            HealthVerificationPolicy verification,
            CircuitBreakerConfiguration circuitBreaker,
            ExponentialBackoffPolicy retry,
            LoggingConfiguration logging) {

        this(
                monitoring,
                verification,
                circuitBreaker,
                retry,
                logging,
                RecoveryPolicy.defaults(),
                ServiceRecoveryPolicies.empty()
        );
    }

    public PhoenixConfiguration(
            MonitoringConfiguration monitoring,
            HealthVerificationPolicy verification,
            CircuitBreakerConfiguration circuitBreaker,
            ExponentialBackoffPolicy retry,
            LoggingConfiguration logging,
            RecoveryPolicy recoveryPolicy) {

        this(
                monitoring,
                verification,
                circuitBreaker,
                retry,
                logging,
                recoveryPolicy,
                ServiceRecoveryPolicies.empty()
        );
    }

    public static PhoenixConfiguration defaults() {

        return new PhoenixConfiguration(

                MonitoringConfiguration.defaults(),

                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(15)
                ),

                new CircuitBreakerConfiguration(
                        3,
                        Duration.ofSeconds(30)
                ),

                new ExponentialBackoffPolicy(
                        3,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(2),
                        2
                ),

                LoggingConfiguration.defaults(),

                RecoveryPolicy.defaults(),

                ServiceRecoveryPolicies.empty()
        );
    }
}
