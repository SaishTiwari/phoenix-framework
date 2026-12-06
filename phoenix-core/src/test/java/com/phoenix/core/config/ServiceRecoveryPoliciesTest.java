
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ServiceRecoveryPoliciesTest {

    @TempDir
    Path temporaryDirectory;

    private final RecoveryPolicy globalPolicy =
            RecoveryPolicy.defaults();

    private final RecoveryPolicy paymentPolicy =
            new RecoveryPolicy(
                    Map.of(
                            FailureType.TIMEOUT,
                            RecoveryAction.RESTART
                    )
            );

    private final ServiceRecoveryPolicies policies =
            new ServiceRecoveryPolicies(
                    Map.of("payment-1", paymentPolicy)
            );

    @Test
    void shouldResolveServiceSpecificAction() {

        assertEquals(
                RecoveryAction.RESTART,
                policies.resolveAction(
                        "payment-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldInheritUnspecifiedFailureType() {

        assertEquals(
                RecoveryAction.REROUTE,
                policies.resolveAction(
                        "payment-1",
                        FailureType.NETWORK,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldInheritGlobalPolicyForUnknownService() {

        assertEquals(
                RecoveryAction.ISOLATE,
                policies.resolveAction(
                        "inventory-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldRespectExplicitNoneOverride() {

        ServiceRecoveryPolicies disabled =
                policies.withOverride(
                        "payment-1",
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.NONE
                                )
                        )
                );

        assertEquals(
                RecoveryAction.NONE,
                disabled.resolveAction(
                        "payment-1",
                        FailureType.CRASH,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldSupportMultipleServicePolicies() {

        ServiceRecoveryPolicies updated =
                policies.withOverride(
                        "inventory-1",
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.TIMEOUT,
                                        RecoveryAction.REROUTE
                                )
                        )
                );

        assertEquals(
                RecoveryAction.RESTART,
                updated.resolveAction(
                        "payment-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );

        assertEquals(
                RecoveryAction.REROUTE,
                updated.resolveAction(
                        "inventory-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldPreserveOriginalPoliciesAfterOverride() {

        ServiceRecoveryPolicies updated =
                policies.withOverride(
                        "inventory-1",
                        paymentPolicy
                );

        assertFalse(
                policies.hasOverride("inventory-1")
        );

        assertTrue(
                updated.hasOverride("inventory-1")
        );
    }

    @Test
    void shouldReplaceExistingServicePolicy() {

        ServiceRecoveryPolicies updated =
                policies.withOverride(
                        "payment-1",
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.TIMEOUT,
                                        RecoveryAction.NONE
                                )
                        )
                );

        assertEquals(
                RecoveryAction.NONE,
                updated.resolveAction(
                        "payment-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );

        assertEquals(
                RecoveryAction.RESTART,
                policies.resolveAction(
                        "payment-1",
                        FailureType.TIMEOUT,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldDefensivelyCopyPolicyMap() {

        Map<String, RecoveryPolicy> source =
                new HashMap<>();

        source.put("payment-1", paymentPolicy);

        ServiceRecoveryPolicies copied =
                new ServiceRecoveryPolicies(source);

        source.clear();

        assertTrue(copied.hasOverride("payment-1"));
    }

    @Test
    void shouldExposeImmutablePolicies() {

        assertThrows(
                UnsupportedOperationException.class,
                () -> policies.overrides().clear()
        );
    }

    @Test
    void shouldSupportEmptyServicePolicies() {

        ServiceRecoveryPolicies empty =
                ServiceRecoveryPolicies.empty();

        assertTrue(empty.overrides().isEmpty());

        assertEquals(
                RecoveryAction.RESTART,
                empty.resolveAction(
                        "payment-1",
                        FailureType.CRASH,
                        globalPolicy
                )
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> policies.resolveAction(
                        " ",
                        FailureType.CRASH,
                        globalPolicy
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ServiceRecoveryPolicies(
                        Map.of(" ", paymentPolicy)
                )
        );
    }

    @Test
    void shouldRejectNullArguments() {

        assertThrows(
                NullPointerException.class,
                () -> new ServiceRecoveryPolicies(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> policies.resolveAction(
                        null,
                        FailureType.CRASH,
                        globalPolicy
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> policies.resolveAction(
                        "payment-1",
                        null,
                        globalPolicy
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> policies.resolveAction(
                        "payment-1",
                        FailureType.CRASH,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> policies.withOverride(
                        "payment-1",
                        null
                )
        );
    }

    @Test
    void shouldLoadServicePolicyFromProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "RESTART"
        );

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(properties);

        assertEquals(
                RecoveryAction.RESTART,
                configuration.serviceRecoveryPolicies()
                        .resolveAction(
                                "payment-1",
                                FailureType.TIMEOUT,
                                configuration.recoveryPolicy()
                        )
        );
    }

    @Test
    void shouldLoadMultipleActionsForSameService() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "RESTART"
        );

        properties.setProperty(
                "service.payment-1.recovery.strategy.NETWORK",
                "ISOLATE"
        );

        ServiceRecoveryPolicies loaded =
                new ConfigurationLoader()
                        .load(properties)
                        .serviceRecoveryPolicies();

        assertEquals(
                2,
                loaded.overrides()
                        .get("payment-1")
                        .actions()
                        .size()
        );
    }

    @Test
    void shouldInheritCustomizedGlobalPolicy() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "ISOLATE"
        );

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "RESTART"
        );

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(properties);

        assertEquals(
                RecoveryAction.ISOLATE,
                configuration.serviceRecoveryPolicies()
                        .resolveAction(
                                "payment-1",
                                FailureType.CRASH,
                                configuration.recoveryPolicy()
                        )
        );
    }

    @Test
    void shouldAcceptCaseInsensitiveActionValue() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "  restart  "
        );

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(properties);

        assertEquals(
                RecoveryAction.RESTART,
                configuration.serviceRecoveryPolicies()
                        .resolveAction(
                                "payment-1",
                                FailureType.TIMEOUT,
                                configuration.recoveryPolicy()
                        )
        );
    }

    @Test
    void shouldRejectInvalidServicePolicyAction() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "INVALID"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader().load(properties)
        );
    }

    @Test
    void shouldRejectInvalidServiceFailureType() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.INVALID",
                "RESTART"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader().load(properties)
        );
    }

    @Test
    void shouldRejectMalformedServiceProperty() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.timeout",
                "1000"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader().load(properties)
        );
    }

    @Test
    void shouldRejectInvalidServiceIdInProperty() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment.1.recovery.strategy.CRASH",
                "RESTART"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ConfigurationLoader().load(properties)
        );
    }

    @Test
    void shouldLoadServicePoliciesFromActualFile()
            throws IOException {

        Path file =
                temporaryDirectory.resolve("phoenix.properties");

        Files.writeString(file, """
                recovery.strategy.TIMEOUT=ISOLATE
                service.payment-1.recovery.strategy.TIMEOUT=RESTART
                service.inventory-1.recovery.strategy.TIMEOUT=REROUTE
                """);

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(file);

        ServiceRecoveryPolicies loaded =
                configuration.serviceRecoveryPolicies();

        assertEquals(
                RecoveryAction.RESTART,
                loaded.resolveAction(
                        "payment-1",
                        FailureType.TIMEOUT,
                        configuration.recoveryPolicy()
                )
        );

        assertEquals(
                RecoveryAction.REROUTE,
                loaded.resolveAction(
                        "inventory-1",
                        FailureType.TIMEOUT,
                        configuration.recoveryPolicy()
                )
        );

        assertEquals(
                RecoveryAction.ISOLATE,
                loaded.resolveAction(
                        "notification-1",
                        FailureType.TIMEOUT,
                        configuration.recoveryPolicy()
                )
        );
    }

    @Test
    void shouldDefaultToEmptyServiceOverrides() {

        assertTrue(
                PhoenixConfiguration.defaults()
                        .serviceRecoveryPolicies()
                        .overrides()
                        .isEmpty()
        );
    }
}
