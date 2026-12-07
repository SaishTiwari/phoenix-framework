
package com.phoenix.core.config;

import com.phoenix.core.failure.FailureType;
import com.phoenix.core.recovery.RecoveryTracker;
import com.phoenix.core.recovery.RecoveryStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class UnifiedConfigurationTest {

    private final ConfigurationLoader loader =
            new ConfigurationLoader();

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldProvideDefaultRecoveryCooldown() {

        PhoenixConfiguration configuration =
                PhoenixConfiguration.defaults();

        assertEquals(
                Duration.ofSeconds(30),
                configuration.recovery().cooldown()
        );
    }

    @Test
    void shouldLoadDefaultCooldownFromEmptyProperties() {

        PhoenixConfiguration configuration =
                loader.load(new Properties());

        assertEquals(
                Duration.ofSeconds(30),
                configuration.recovery().cooldown()
        );
    }

    @Test
    void shouldLoadCustomRecoveryCooldown() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "5000"
        );

        PhoenixConfiguration configuration =
                loader.load(properties);

        assertEquals(
                Duration.ofSeconds(5),
                configuration.recovery().cooldown()
        );
    }

    @Test
    void shouldAllowDisabledRecoveryCooldown() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "0"
        );

        assertEquals(
                Duration.ZERO,
                loader.load(properties)
                        .recovery().cooldown()
        );
    }

    @Test
    void shouldRejectNegativeRecoveryCooldown() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "-100"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectInvalidRecoveryCooldown() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "invalid"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectOverflowingRecoveryCooldown() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                Long.toString(Long.MAX_VALUE)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldLoadCooldownFromExternalFile()
            throws Exception {

        Path path = temporaryDirectory.resolve(
                "phoenix.properties"
        );

        Files.writeString(
                path,
                "recovery.cooldownMillis=12000\n"
        );

        PhoenixConfiguration configuration =
                loader.load(path);

        assertEquals(
                Duration.ofSeconds(12),
                configuration.recovery().cooldown()
        );
    }

    @Test
    void shouldPreserveGlobalRecoveryPolicy() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "5000"
        );

        properties.setProperty(
                "recovery.strategy.CRASH",
                "ISOLATE"
        );

        PhoenixConfiguration configuration =
                loader.load(properties);

        assertEquals(
                RecoveryAction.ISOLATE,
                configuration.recoveryPolicy()
                        .getAction(FailureType.CRASH)
        );
    }

    @Test
    void shouldPreserveServiceSpecificRecoveryPolicy() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "5000"
        );

        properties.setProperty(
                "service.payment-1.recovery.strategy.NETWORK",
                "RESTART"
        );

        PhoenixConfiguration configuration =
                loader.load(properties);

        assertEquals(
                RecoveryAction.RESTART,
                configuration.serviceRecoveryPolicies()
                        .resolveAction(
                                "payment-1",
                                FailureType.NETWORK,
                                configuration.recoveryPolicy()
                        )
        );
    }

    @Test
    void shouldPreservePreviousConstructorCompatibility() {

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        PhoenixConfiguration configuration =
                new PhoenixConfiguration(
                        defaults.monitoring(),
                        defaults.verification(),
                        defaults.circuitBreaker(),
                        defaults.retry(),
                        defaults.logging(),
                        defaults.recoveryPolicy(),
                        defaults.serviceRecoveryPolicies()
                );

        assertEquals(
                RecoveryConfiguration.defaults(),
                configuration.recovery()
        );
    }

    @Test
    void shouldRejectNullRecoveryConfiguration() {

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
                        defaults.recoveryPolicy(),
                        defaults.serviceRecoveryPolicies(),
                        null
                )
        );
    }

    @Test
    void shouldApplyLoadedCooldownToRecoveryTracker() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "2000"
        );

        PhoenixConfiguration configuration =
                loader.load(properties);

        AtomicLong clock = new AtomicLong();

        RecoveryTracker tracker =
                new RecoveryTracker(
                        configuration.recovery(),
                        clock::get
                );

        tracker.recordOutcome(
                "payment-1",
                RecoveryStatus.FAILED
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );

        clock.set(
                Duration.ofMillis(1999).toNanos()
        );

        assertTrue(
                tracker.isInCooldown("payment-1")
        );

        clock.set(
                Duration.ofMillis(2000).toNanos()
        );

        assertFalse(
                tracker.isInCooldown("payment-1")
        );
    }
}
