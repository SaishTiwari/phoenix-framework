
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
import java.util.regex.Pattern;

public final class ConfigurationLoader {

    private static final String SERVICE_PREFIX =
            "service.";

    private static final String STRATEGY_SEPARATOR =
            ".recovery.strategy.";

    private static final Pattern SERVICE_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9_-]+");

    private static final Set<String> SUPPORTED_KEYS = Set.of(
            "monitoring.heartbeatTimeoutMillis",
            "monitoring.intervalMillis",
            "monitoring.healthCheckTimeoutMillis",

            "recovery.verification.maxAttempts",
            "recovery.verification.retryDelayMillis",
            "recovery.verification.timeoutMillis",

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

    public PhoenixConfiguration load(Path path)
            throws IOException {

        Objects.requireNonNull(
                path,
                "Configuration path must not be null"
        );

        Properties properties = new Properties();

        try (Reader reader = Files.newBufferedReader(path)) {

            properties.load(reader);
        }

        return load(properties);
    }

    public PhoenixConfiguration load(Properties properties) {

        Objects.requireNonNull(
                properties,
                "Properties must not be null"
        );

        validateKeys(properties);

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        MonitoringConfiguration monitoring =
                new MonitoringConfiguration(

                        readDuration(
                                properties,
                                "monitoring.heartbeatTimeoutMillis",
                                defaults.monitoring().heartbeatTimeout()
                        ),

                        readDuration(
                                properties,
                                "monitoring.intervalMillis",
                                defaults.monitoring().monitoringInterval()
                        ),

                        readDuration(
                                properties,
                                "monitoring.healthCheckTimeoutMillis",
                                defaults.monitoring().healthCheckTimeout()
                        )
                );

        HealthVerificationPolicy verification =
                new HealthVerificationPolicy(

                        readInt(
                                properties,
                                "recovery.verification.maxAttempts",
                                defaults.verification().maxAttempts()
                        ),

                        readDuration(
                                properties,
                                "recovery.verification.retryDelayMillis",
                                defaults.verification().retryDelay()
                        ),

                        readDuration(
                                properties,
                                "recovery.verification.timeoutMillis",
                                defaults.verification().verificationTimeout()
                        )
                );

        CircuitBreakerConfiguration circuitBreaker =
                new CircuitBreakerConfiguration(

                        readInt(
                                properties,
                                "circuitBreaker.failureThreshold",
                                defaults.circuitBreaker().failureThreshold()
                        ),

                        readDuration(
                                properties,
                                "circuitBreaker.openDurationMillis",
                                defaults.circuitBreaker().openDuration()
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
                                defaults.logging().eventStoreCapacity()
                        )
                );

        RecoveryPolicy recoveryPolicy =
                readRecoveryPolicy(properties);

        ServiceRecoveryPolicies serviceRecoveryPolicies =
                readServiceRecoveryPolicies(properties);

        PhoenixConfiguration configuration =
                new PhoenixConfiguration(
                        monitoring,
                        verification,
                        circuitBreaker,
                        retry,
                        logging,
                        recoveryPolicy,
                        serviceRecoveryPolicies
                );

        ConfigurationValidator.validate(configuration);

        return configuration;
    }

    private void validateKeys(Properties properties) {

        for (var entry : properties.entrySet()) {

            if (!(entry.getKey() instanceof String)
                    || !(entry.getValue() instanceof String)) {

                throw new IllegalArgumentException(
                        "Configuration keys and values must be strings"
                );
            }
        }

        for (String key : properties.stringPropertyNames()) {

            if (SUPPORTED_KEYS.contains(key)) {

                continue;
            }

            if (key.startsWith(SERVICE_PREFIX)) {

                parseServicePolicyKey(key);

                continue;
            }

            throw new IllegalArgumentException(
                    "Unknown configuration property: " + key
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
                    "Invalid integer for configuration property: " + key,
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

            long milliseconds =
                    Long.parseLong(value.trim());

            Duration duration =
                    Duration.ofMillis(milliseconds);

            duration.toNanos();

            return duration;

        } catch (NumberFormatException | ArithmeticException exception) {

            throw new IllegalArgumentException(
                    "Invalid duration for configuration property: " + key,
                    exception
            );
        }
    }

    private RecoveryPolicy readRecoveryPolicy(
            Properties properties) {

        Map<FailureType, RecoveryAction> overrides =
                new EnumMap<>(FailureType.class);

        for (FailureType failureType : FailureType.values()) {

            String key =
                    "recovery.strategy." + failureType.name();

            String value = properties.getProperty(key);

            if (value != null) {

                overrides.put(
                        failureType,
                        parseRecoveryAction(key, value)
                );
            }
        }

        return RecoveryPolicy.defaults()
                .withOverrides(overrides);
    }

    private ServiceRecoveryPolicies readServiceRecoveryPolicies(
            Properties properties) {

        Map<String, Map<FailureType, RecoveryAction>>
                groupedPolicies = new HashMap<>();

        for (String key : properties.stringPropertyNames()) {

            if (!key.startsWith(SERVICE_PREFIX)) {

                continue;
            }

            ServicePolicyKey parsedKey =
                    parseServicePolicyKey(key);

            RecoveryAction action =
                    parseRecoveryAction(
                            key,
                            properties.getProperty(key)
                    );

            groupedPolicies.computeIfAbsent(
                    parsedKey.serviceId(),
                    id -> new EnumMap<>(FailureType.class)
            ).put(
                    parsedKey.failureType(),
                    action
            );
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

    private RecoveryAction parseRecoveryAction(
            String key,
            String value) {

        try {

            return RecoveryAction.valueOf(
                    value.trim()
                            .toUpperCase(Locale.ROOT)
            );

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "Invalid recovery action for property: " + key,
                    exception
            );
        }
    }

    private ServicePolicyKey parseServicePolicyKey(
            String key) {

        int separatorIndex =
                key.indexOf(
                        STRATEGY_SEPARATOR,
                        SERVICE_PREFIX.length()
                );

        if (separatorIndex < 0) {

            throw new IllegalArgumentException(
                    "Invalid service recovery property: " + key
            );
        }

        String serviceId =
                key.substring(
                        SERVICE_PREFIX.length(),
                        separatorIndex
                );

        if (!SERVICE_ID_PATTERN.matcher(serviceId).matches()) {

            throw new IllegalArgumentException(
                    "Invalid service ID in property: " + key
            );
        }

        String failureTypeValue =
                key.substring(
                        separatorIndex
                                + STRATEGY_SEPARATOR.length()
                );

        try {

            FailureType failureType =
                    FailureType.valueOf(failureTypeValue);

            return new ServicePolicyKey(
                    serviceId,
                    failureType
            );

        } catch (IllegalArgumentException exception) {

            throw new IllegalArgumentException(
                    "Invalid failure type in property: " + key,
                    exception
            );
        }
    }

    private record ServicePolicyKey(
            String serviceId,
            FailureType failureType) {
    }
}
