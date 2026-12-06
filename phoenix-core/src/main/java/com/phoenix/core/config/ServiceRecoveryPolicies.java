
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public record ServiceRecoveryPolicies(
        Map<String, RecoveryPolicy> overrides) {

    public ServiceRecoveryPolicies {

        Objects.requireNonNull(
                overrides,
                "Service recovery policies must not be null"
        );

        for (String serviceId : overrides.keySet()) {

            validateServiceId(serviceId);
        }

        overrides = Map.copyOf(overrides);
    }

    public static ServiceRecoveryPolicies empty() {

        return new ServiceRecoveryPolicies(Map.of());
    }

    public RecoveryAction resolveAction(
            String serviceId,
            FailureType failureType,
            RecoveryPolicy globalPolicy) {

        validateServiceId(serviceId);

        Objects.requireNonNull(
                failureType,
                "Failure type must not be null"
        );

        Objects.requireNonNull(
                globalPolicy,
                "Global recovery policy must not be null"
        );

        RecoveryPolicy servicePolicy =
                overrides.get(serviceId);

        if (servicePolicy != null
                && servicePolicy.actions()
                .containsKey(failureType)) {

            return servicePolicy.getAction(failureType);
        }

        return globalPolicy.getAction(failureType);
    }

    public ServiceRecoveryPolicies withOverride(
            String serviceId,
            RecoveryPolicy policy) {

        validateServiceId(serviceId);

        Objects.requireNonNull(
                policy,
                "Service recovery policy must not be null"
        );

        Map<String, RecoveryPolicy> updated =
                new HashMap<>(overrides);

        updated.put(serviceId, policy);

        return new ServiceRecoveryPolicies(updated);
    }

    public boolean hasOverride(String serviceId) {

        validateServiceId(serviceId);

        return overrides.containsKey(serviceId);
    }

    private static void validateServiceId(String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }
    }
}
