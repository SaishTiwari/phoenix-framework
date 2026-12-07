
package com.phoenix.core;

import com.phoenix.core.config.ConfigurationLoader;
import com.phoenix.core.config.PhoenixConfiguration;
import com.phoenix.core.config.RecoveryAction;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.failure.FailureType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class PhoenixFrameworkInitializationTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void shouldInitializeWithDefaultConfiguration() {

        try (PhoenixFramework phoenix =
                     new PhoenixFramework()) {

            assertEquals(
                    PhoenixConfiguration.defaults(),
                    phoenix.getConfiguration()
            );
        }
    }

    @Test
    void shouldInitializeWithCustomConfiguration() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.cooldownMillis",
                "5000"
        );

        PhoenixConfiguration configuration =
                new ConfigurationLoader()
                        .load(properties);

        try (PhoenixFramework phoenix =
                     new PhoenixFramework(configuration)) {

            assertSame(
                    configuration,
                    phoenix.getConfiguration()
            );

            assertEquals(
                    Duration.ofSeconds(5),
                    phoenix.getConfiguration()
                            .recovery()
                            .cooldown()
            );
        }
    }

    @Test
    void shouldInitializeFromExternalConfiguration()
            throws Exception {

        Path configurationPath =
                temporaryDirectory.resolve(
                        "phoenix.properties"
                );

        Files.writeString(
                configurationPath,
                """
                monitoring.intervalMillis=1000
                recovery.cooldownMillis=5000
                logging.eventStoreCapacity=200
                """
        );

        try (PhoenixFramework phoenix =
                     PhoenixFramework.fromConfiguration(
                             configurationPath
                     )) {

            assertEquals(
                    Duration.ofSeconds(1),
                    phoenix.getConfiguration()
                            .monitoring()
                            .monitoringInterval()
            );

            assertEquals(
                    Duration.ofSeconds(5),
                    phoenix.getConfiguration()
                            .recovery()
                            .cooldown()
            );

            assertEquals(
                    200,
                    phoenix.getConfiguration()
                            .logging()
                            .eventStoreCapacity()
            );
        }
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixFramework(null)
        );
    }

    @Test
    void shouldRejectInvalidExternalConfiguration()
            throws Exception {

        Path configurationPath =
                temporaryDirectory.resolve(
                        "invalid.properties"
                );

        Files.writeString(
                configurationPath,
                "recovery.cooldownMillis=-100\n"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> PhoenixFramework.fromConfiguration(
                        configurationPath
                )
        );
    }

    @Test
    void shouldRejectMissingConfigurationFile() {

        Path missingPath =
                temporaryDirectory.resolve(
                        "missing.properties"
                );

        assertThrows(
                java.io.IOException.class,
                () -> PhoenixFramework.fromConfiguration(
                        missingPath
                )
        );
    }

    @Test
    void shouldNotAutomaticallyStartMonitoring() {

        try (PhoenixFramework phoenix =
                     new PhoenixFramework()) {

            assertFalse(phoenix.isRunning());

            assertFalse(phoenix.isClosed());
        }
    }

    @Test
    void shouldPublishConfigurationLoadedEvent() {

        try (PhoenixFramework phoenix =
                     new PhoenixFramework()) {

            List<PhoenixEvent> events =
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.POLICY_LOADED
                            );

            assertEquals(1, events.size());

            PhoenixEvent event = events.getFirst();

            assertEquals(
                    "phoenix-framework",
                    event.serviceId()
            );

            assertEquals(
                    EventSeverity.INFO,
                    event.severity()
            );
        }
    }

    @Test
    void shouldIncludeConfigurationMetadata() {

        try (PhoenixFramework phoenix =
                     new PhoenixFramework()) {

            PhoenixEvent event =
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.POLICY_LOADED
                            )
                            .getFirst();

            assertEquals(
                    "15000",
                    event.metadata().get(
                            "heartbeatTimeoutMillis"
                    )
            );

            assertEquals(
                    "5000",
                    event.metadata().get(
                            "monitoringIntervalMillis"
                    )
            );

            assertEquals(
                    "30000",
                    event.metadata().get(
                            "recoveryCooldownMillis"
                    )
            );

            assertEquals(
                    "3",
                    event.metadata().get(
                            "circuitBreakerFailureThreshold"
                    )
            );

            assertEquals(
                    "10000",
                    event.metadata().get(
                            "eventStoreCapacity"
                    )
            );
        }
    }

    @Test
    void shouldPreserveCustomRecoveryPolicies() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "ISOLATE"
        );

        properties.setProperty(
                "service.payment-1.recovery.strategy.CRASH",
                "RESTART"
        );

        PhoenixConfiguration configuration =
                new ConfigurationLoader()
                        .load(properties);

        try (PhoenixFramework phoenix =
                     new PhoenixFramework(configuration)) {

            assertEquals(
                    RecoveryAction.ISOLATE,
                    phoenix.getConfiguration()
                            .recoveryPolicy()
                            .getAction(FailureType.CRASH)
            );

            assertEquals(
                    RecoveryAction.RESTART,
                    phoenix.getConfiguration()
                            .serviceRecoveryPolicies()
                            .resolveAction(
                                    "payment-1",
                                    FailureType.CRASH,
                                    configuration.recoveryPolicy()
                            )
            );
        }
    }

    @Test
    void shouldInitializeWithAllRecoveryActionsDisabled() {

        Properties properties = new Properties();

        for (FailureType failureType
                : FailureType.values()) {

            properties.setProperty(
                    "recovery.strategy."
                            + failureType.name(),
                    "NONE"
            );
        }

        PhoenixConfiguration configuration =
                new ConfigurationLoader()
                        .load(properties);

        try (PhoenixFramework phoenix =
                     new PhoenixFramework(configuration)) {

            for (FailureType failureType
                    : FailureType.values()) {

                assertEquals(
                        RecoveryAction.NONE,
                        phoenix.getConfiguration()
                                .recoveryPolicy()
                                .getAction(failureType)
                );
            }
        }
    }

    @Test
    void shouldMaintainIndependentFrameworkInstances() {

        try (PhoenixFramework first =
                     new PhoenixFramework();

             PhoenixFramework second =
                     new PhoenixFramework()) {

            assertNotSame(
                    first.getEventTimeline(),
                    second.getEventTimeline()
            );

            PhoenixEvent firstEvent =
                    first.getEventTimeline()
                            .getAllEvents()
                            .getFirst();

            PhoenixEvent secondEvent =
                    second.getEventTimeline()
                            .getAllEvents()
                            .getFirst();

            assertNotEquals(
                    firstEvent.eventId(),
                    secondEvent.eventId()
            );

            first.close();

            assertTrue(first.isClosed());

            assertFalse(second.isClosed());
        }
    }

    @Test
    void shouldCloseFramework() {

        PhoenixFramework phoenix =
                new PhoenixFramework();

        phoenix.close();

        assertTrue(phoenix.isClosed());

        assertFalse(phoenix.isRunning());
    }

    @Test
    void shouldSupportRepeatedCloseCalls() {

        try (PhoenixFramework phoenix =
                     new PhoenixFramework()) {

            phoenix.close();

            assertDoesNotThrow(phoenix::close);

            assertTrue(phoenix.isClosed());
        }
    }

    @Test
    void shouldSupportTryWithResources() {

        PhoenixFramework phoenix =
                new PhoenixFramework();

        try (phoenix) {

            assertFalse(phoenix.isClosed());
        }

        assertTrue(phoenix.isClosed());
    }
}
