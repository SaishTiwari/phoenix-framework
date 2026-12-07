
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
        ServiceRecoveryPolicies serviceRecoveryPolicies,
        RecoveryConfiguration recovery) {

    public PhoenixConfiguration {

        Objects.requireNonNull(monitoring);
        Objects.requireNonNull(verification);
        Objects.requireNonNull(circuitBreaker);
        Objects.requireNonNull(retry);
        Objects.requireNonNull(logging);
        Objects.requireNonNull(recoveryPolicy);
        Objects.requireNonNull(serviceRecoveryPolicies);
        Objects.requireNonNull(recovery);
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
                ServiceRecoveryPolicies.empty(),
                RecoveryConfiguration.defaults()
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
                ServiceRecoveryPolicies.empty(),
                RecoveryConfiguration.defaults()
        );
    }

    public PhoenixConfiguration(
            MonitoringConfiguration monitoring,
            HealthVerificationPolicy verification,
            CircuitBreakerConfiguration circuitBreaker,
            ExponentialBackoffPolicy retry,
            LoggingConfiguration logging,
            RecoveryPolicy recoveryPolicy,
            ServiceRecoveryPolicies serviceRecoveryPolicies) {

        this(
                monitoring,
                verification,
                circuitBreaker,
                retry,
                logging,
                recoveryPolicy,
                serviceRecoveryPolicies,
                RecoveryConfiguration.defaults()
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

                ServiceRecoveryPolicies.empty(),

                RecoveryConfiguration.defaults()
        );
    }
}
