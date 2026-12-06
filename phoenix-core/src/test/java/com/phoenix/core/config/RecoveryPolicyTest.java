
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;

import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryPolicyTest {

    @Test
    void shouldProvideDefaultRecoveryActions() {

        RecoveryPolicy policy =
                RecoveryPolicy.defaults();

        assertEquals(
                RecoveryAction.RESTART,
                policy.getAction(FailureType.CRASH)
        );

        assertEquals(
                RecoveryAction.ISOLATE,
                policy.getAction(FailureType.TIMEOUT)
        );

        assertEquals(
                RecoveryAction.REROUTE,
                policy.getAction(FailureType.NETWORK)
        );

        assertEquals(
                RecoveryAction.ISOLATE,
                policy.getAction(FailureType.DEPENDENCY)
        );

        assertEquals(
                RecoveryAction.NONE,
                policy.getAction(FailureType.UNKNOWN)
        );
    }

    @Test
    void shouldReturnNoneForUnconfiguredFailureType() {

        RecoveryPolicy policy =
                new RecoveryPolicy(Map.of());

        assertEquals(
                RecoveryAction.NONE,
                policy.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldApplyCustomRecoveryAction() {

        RecoveryPolicy policy =
                new RecoveryPolicy(
                        Map.of(
                                FailureType.CRASH,
                                RecoveryAction.ISOLATE
                        )
                );

        assertEquals(
                RecoveryAction.ISOLATE,
                policy.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldApplyOverridesWithoutChangingOriginalPolicy() {

        RecoveryPolicy original =
                RecoveryPolicy.defaults();

        RecoveryPolicy modified =
                original.withOverrides(
                        Map.of(
                                FailureType.CRASH,
                                RecoveryAction.REROUTE
                        )
                );

        assertEquals(
                RecoveryAction.RESTART,
                original.getAction(FailureType.CRASH)
        );

        assertEquals(
                RecoveryAction.REROUTE,
                modified.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldPreserveUnmodifiedRecoveryActions() {

        RecoveryPolicy policy =
                RecoveryPolicy.defaults()
                        .withOverrides(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.NONE
                                )
                        );

        assertEquals(
                RecoveryAction.ISOLATE,
                policy.getAction(FailureType.TIMEOUT)
        );

        assertEquals(
                RecoveryAction.REROUTE,
                policy.getAction(FailureType.NETWORK)
        );
    }

    @Test
    void shouldDefensivelyCopyActionMap() {

        Map<FailureType, RecoveryAction> actions =
                new EnumMap<>(FailureType.class);

        actions.put(
                FailureType.CRASH,
                RecoveryAction.RESTART
        );

        RecoveryPolicy policy =
                new RecoveryPolicy(actions);

        actions.put(
                FailureType.CRASH,
                RecoveryAction.NONE
        );

        assertEquals(
                RecoveryAction.RESTART,
                policy.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldExposeImmutableActions() {

        RecoveryPolicy policy =
                RecoveryPolicy.defaults();

        assertThrows(
                UnsupportedOperationException.class,
                () -> policy.actions().clear()
        );
    }

    @Test
    void shouldRejectNullActionMap() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryPolicy(null)
        );
    }

    @Test
    void shouldRejectNullFailureType() {

        assertThrows(
                NullPointerException.class,
                () -> RecoveryPolicy.defaults()
                        .getAction(null)
        );
    }

    @Test
    void shouldRejectNullOverrides() {

        assertThrows(
                NullPointerException.class,
                () -> RecoveryPolicy.defaults()
                        .withOverrides(null)
        );
    }

    @Test
    void shouldLoadRecoveryActionFromProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "ISOLATE"
        );

        RecoveryPolicy policy =
                new ConfigurationLoader()
                        .load(properties)
                        .recoveryPolicy();

        assertEquals(
                RecoveryAction.ISOLATE,
                policy.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldAcceptCaseInsensitiveRecoveryAction() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "  reroute  "
        );

        RecoveryPolicy policy =
                new ConfigurationLoader()
                        .load(properties)
                        .recoveryPolicy();

        assertEquals(
                RecoveryAction.REROUTE,
                policy.getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldRejectUnsupportedRecoveryAction() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "INVALID"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader()
                        .load(properties)
        );
    }

    @Test
    void shouldRejectUnknownFailureTypeProperty() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.INVALID",
                "RESTART"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader()
                        .load(properties)
        );
    }

    @Test
    void shouldLoadDefaultRecoveryPolicyWhenUnspecified() {

        assertEquals(
                RecoveryPolicy.defaults(),
                new ConfigurationLoader()
                        .load(new Properties())
                        .recoveryPolicy()
        );
    }

    @Test
    void shouldRejectNullRecoveryPolicyInConfiguration() {

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        defaults.monitoring(),
                        defaults.verification(),
                        defaults.circuitBreaker(),
                        defaults.retry(),
                        defaults.logging(),
                        null
                )
        );
    }
}
