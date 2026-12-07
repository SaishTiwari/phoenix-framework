
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;
import com.phoenix.core.recovery.HealthVerificationPolicy;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ConfigurationLoader {

    private static final Set<String> SUPPORTED_KEYS =
            Set.of(
                    "monitoring.heartbeatTimeoutMillis",
                    "monitoring.intervalMillis",
                    "monitoring.healthCheckTimeoutMillis",

                    "recovery.verification.maxAttempts",
                    "recovery.verification.retryDelayMillis",
                    "recovery.verification.timeoutMillis",

                    "recovery.cooldownMillis",

                    "circuitBreaker.failureThreshold",
                    "circuitBreaker.openDurationMillis",

                    "retry.maxAttempts",
                    "retry.initialDelayMillis",
                    "retry.maxDelayMillis",
                    "retry.multiplier",

                    "logging.eventStoreCapacity",

                    "recovery.strategy.CRASH",
                    "recovery.strategy.TIMEOUT",
                    "recovery.strategy.NETWORK",
                    "recovery.strategy.DEPENDENCY",
                    "recovery.strategy.UNKNOWN"
            );

    private static final Pattern SERVICE_POLICY_PATTERN =
            Pattern.compile(
                    "service\\.([A-Za-z0-9_-]+)"
                            + "\\.recovery\\.strategy\\."
                            + "(CRASH|TIMEOUT|NETWORK|DEPENDENCY|UNKNOWN)"
            );

    public PhoenixConfiguration load(Path path)
            throws IOException {

        Objects.requireNonNull(path);

        Properties properties = new Properties();

        try (Reader reader = Files.newBufferedReader(path)) {

            properties.load(reader);
        }

        return load(properties);
    }

    public PhoenixConfiguration load(
            Properties properties) {

        Objects.requireNonNull(properties);

        validateKeys(properties);

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        MonitoringConfiguration monitoring =
                new MonitoringConfiguration(

                        readDuration(
                                properties,
                                "monitoring.heartbeatTimeoutMillis",
                                defaults.monitoring()
                                        .heartbeatTimeout()
                        ),

                        readDuration(
                                properties,
                                "monitoring.intervalMillis",
                                defaults.monitoring()
                                        .monitoringInterval()
                        ),

                        readDuration(
                                properties,
                                "monitoring.healthCheckTimeoutMillis",
                                defaults.monitoring()
                                        .healthCheckTimeout()
                        )
                );

        HealthVerificationPolicy verification =
                new HealthVerificationPolicy(

                        readInt(
                                properties,
                                "recovery.verification.maxAttempts",
                                defaults.verification()
                                        .maxAttempts()
                        ),

                        readDuration(
                                properties,
                                "recovery.verification.retryDelayMillis",
                                defaults.verification()
                                        .retryDelay()
                        ),

                        readDuration(
                                properties,
                                "recovery.verification.timeoutMillis",
                                defaults.verification()
                                        .verificationTimeout()
                        )
                );

        CircuitBreakerConfiguration circuitBreaker =
                new CircuitBreakerConfiguration(

                        readInt(
                                properties,
                                "circuitBreaker.failureThreshold",
                                defaults.circuitBreaker()
                                        .failureThreshold()
                        ),

                        readDuration(
                                properties,
                                "circuitBreaker.openDurationMillis",
                                defaults.circuitBreaker()
                                        .openDuration()
                        )
                );

        ExponentialBackoffPolicy retry =
                new ExponentialBackoffPolicy(

                        readInt(
                                properties,
                                "retry.maxAttempts",
                                defaults.retry().maxAttempts()
                        ),

                        readDuration(
                                properties,
                                "retry.initialDelayMillis",
                                defaults.retry().initialDelay()
                        ),

                        readDuration(
                                properties,
                                "retry.maxDelayMillis",
                                defaults.retry().maxDelay()
                        ),

                        readInt(
                                properties,
                                "retry.multiplier",
                                defaults.retry().multiplier()
                        )
                );

        LoggingConfiguration logging =
                new LoggingConfiguration(

                        readInt(
                                properties,
                                "logging.eventStoreCapacity",
                                defaults.logging()
                                        .eventStoreCapacity()
                        )
                );

        RecoveryConfiguration recovery =
                new RecoveryConfiguration(

                        readDuration(
                                properties,
                                "recovery.cooldownMillis",
                                defaults.recovery().cooldown()
                        )
                );

        RecoveryPolicy recoveryPolicy =
                readRecoveryPolicy(
                        properties,
                        defaults.recoveryPolicy()
                );

        ServiceRecoveryPolicies servicePolicies =
                readServiceRecoveryPolicies(properties);

        PhoenixConfiguration configuration =
                new PhoenixConfiguration(
                        monitoring,
                        verification,
                        circuitBreaker,
                        retry,
                        logging,
                        recoveryPolicy,
                        servicePolicies,
                        recovery
                );

        ConfigurationValidator.validate(configuration);

        return configuration;
    }

    private void validateKeys(Properties properties) {

        for (Map.Entry<Object, Object> entry
                : properties.entrySet()) {

            if (!(entry.getKey() instanceof String key)
                    || !(entry.getValue() instanceof String)) {

                throw new IllegalArgumentException(
                        "Configuration keys and values must be strings"
                );
            }
        }

        for (String key : properties.stringPropertyNames()) {

            if (!SUPPORTED_KEYS.contains(key)
                    && !SERVICE_POLICY_PATTERN
                    .matcher(key)
                    .matches()) {

                throw new IllegalArgumentException(
                        "Unknown configuration property: " + key
                );
            }
        }
    }

    private RecoveryPolicy readRecoveryPolicy(
            Properties properties,
            RecoveryPolicy defaults) {

        Map<FailureType, RecoveryAction> overrides =
                new EnumMap<>(FailureType.class);

        for (FailureType failureType
                : FailureType.values()) {

            String key =
                    "recovery.strategy."
                            + failureType.name();

            String value = properties.getProperty(key);

            if (value != null) {

                overrides.put(
                        failureType,
                        readAction(key, value)
                );
            }
        }

        return defaults.withOverrides(overrides);
    }

    private ServiceRecoveryPolicies readServiceRecoveryPolicies(
            Properties properties) {

        Map<String, Map<FailureType, RecoveryAction>>
                groupedPolicies = new HashMap<>();

        for (String key : properties.stringPropertyNames()) {

            Matcher matcher =
                    SERVICE_POLICY_PATTERN.matcher(key);

            if (!matcher.matches()) {

                continue;
            }

            String serviceId = matcher.group(1);

            FailureType failureType =
                    FailureType.valueOf(matcher.group(2));

            RecoveryAction action =
                    readAction(
                            key,
                            properties.getProperty(key)
                    );

            groupedPolicies.computeIfAbsent(
                    serviceId,
                    id -> new EnumMap<>(FailureType.class)
            ).put(failureType, action);
        }

        Map<String, RecoveryPolicy> policies =
                new HashMap<>();

        groupedPolicies.forEach(
                (serviceId, actions) ->
                        policies.put(
                                serviceId,
                                new RecoveryPolicy(actions)
                        )
        );

        return new ServiceRecoveryPolicies(policies);
    }

    private RecoveryAction readAction(
            String key,
            String value) {

        try {

            return RecoveryAction.valueOf(
                    value.trim().toUpperCase(Locale.ROOT)
            );

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "Invalid recovery action for " + key
                            + ": " + value,
                    exception
            );
        }
    }

    private int readInt(
            Properties properties,
            String key,
            int defaultValue) {

        String value = properties.getProperty(key);

        if (value == null) {

            return defaultValue;
        }

        try {

            return Integer.parseInt(value.trim());

        } catch (NumberFormatException exception) {

            throw new IllegalArgumentException(
                    "Invalid integer for " + key
                            + ": " + value,
                    exception
            );
        }
    }

    private Duration readDuration(
            Properties properties,
            String key,
            Duration defaultValue) {

        String value = properties.getProperty(key);

        if (value == null) {

            return defaultValue;
        }

        try {

            return Duration.ofMillis(
                    Long.parseLong(value.trim())
            );

        } catch (NumberFormatException exception) {

            throw new IllegalArgumentException(
                    "Invalid duration for " + key
                            + ": " + value,
                    exception
            );
        }
    }
}
