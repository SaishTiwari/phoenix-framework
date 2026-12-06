
package com.phoenix.core.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationLoaderTest {

    @TempDir
    Path temporaryDirectory;

    private final ConfigurationLoader loader =
            new ConfigurationLoader();

    @Test
    void shouldLoadDefaultsFromEmptyProperties() {

        PhoenixConfiguration configuration =
                loader.load(new Properties());

        assertEquals(
                PhoenixConfiguration.defaults(),
                configuration
        );
    }

    @Test
    void shouldLoadDefaultsFromEmptyFile()
            throws IOException {

        Path file = temporaryDirectory.resolve(
                "phoenix.properties"
        );

        Files.createFile(file);

        assertEquals(
                PhoenixConfiguration.defaults(),
                loader.load(file)
        );
    }

    @Test
    void shouldLoadMonitoringOverrides() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis",
                "30000"
        );

        properties.setProperty(
                "monitoring.intervalMillis",
                "10000"
        );

        properties.setProperty(
                "monitoring.healthCheckTimeoutMillis",
                "3000"
        );

        MonitoringConfiguration monitoring =
                loader.load(properties).monitoring();

        assertEquals(
                Duration.ofSeconds(30),
                monitoring.heartbeatTimeout()
        );

        assertEquals(
                Duration.ofSeconds(10),
                monitoring.monitoringInterval()
        );

        assertEquals(
                Duration.ofSeconds(3),
                monitoring.healthCheckTimeout()
        );
    }

    @Test
    void shouldLoadVerificationOverrides() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.verification.maxAttempts",
                "8"
        );

        properties.setProperty(
                "recovery.verification.retryDelayMillis",
                "500"
        );

        properties.setProperty(
                "recovery.verification.timeoutMillis",
                "20000"
        );

        var verification =
                loader.load(properties).verification();

        assertEquals(8, verification.maxAttempts());

        assertEquals(
                Duration.ofMillis(500),
                verification.retryDelay()
        );

        assertEquals(
                Duration.ofSeconds(20),
                verification.verificationTimeout()
        );
    }

    @Test
    void shouldLoadCircuitBreakerOverrides() {

        Properties properties = new Properties();

        properties.setProperty(
                "circuitBreaker.failureThreshold",
                "5"
        );

        properties.setProperty(
                "circuitBreaker.openDurationMillis",
                "60000"
        );

        var configuration =
                loader.load(properties).circuitBreaker();

        assertEquals(
                5,
                configuration.failureThreshold()
        );

        assertEquals(
                Duration.ofSeconds(60),
                configuration.openDuration()
        );
    }

    @Test
    void shouldLoadRetryOverrides() {

        Properties properties = new Properties();

        properties.setProperty("retry.maxAttempts", "5");

        properties.setProperty(
                "retry.initialDelayMillis",
                "200"
        );

        properties.setProperty(
                "retry.maxDelayMillis",
                "5000"
        );

        properties.setProperty("retry.multiplier", "3");

        var retry = loader.load(properties).retry();

        assertEquals(5, retry.maxAttempts());

        assertEquals(
                Duration.ofMillis(200),
                retry.initialDelay()
        );

        assertEquals(
                Duration.ofSeconds(5),
                retry.maxDelay()
        );

        assertEquals(3, retry.multiplier());
    }

    @Test
    void shouldLoadLoggingOverride() {

        Properties properties = new Properties();

        properties.setProperty(
                "logging.eventStoreCapacity",
                "5000"
        );

        assertEquals(
                5000,
                loader.load(properties)
                        .logging()
                        .eventStoreCapacity()
        );
    }

    @Test
    void shouldPreserveDefaultsForMissingProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "logging.eventStoreCapacity",
                "5000"
        );

        PhoenixConfiguration configuration =
                loader.load(properties);

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        assertEquals(
                defaults.monitoring(),
                configuration.monitoring()
        );

        assertEquals(
                defaults.verification(),
                configuration.verification()
        );

        assertEquals(
                defaults.circuitBreaker(),
                configuration.circuitBreaker()
        );

        assertEquals(
                defaults.retry(),
                configuration.retry()
        );

        assertEquals(
                5000,
                configuration.logging().eventStoreCapacity()
        );
    }

    @Test
    void shouldLoadCompleteConfigurationFile()
            throws IOException {

        Path file = temporaryDirectory.resolve(
                "phoenix.properties"
        );

        Files.writeString(file, """
                # Monitoring
                monitoring.heartbeatTimeoutMillis=30000
                monitoring.intervalMillis=10000
                monitoring.healthCheckTimeoutMillis=3000

                # Recovery
                recovery.verification.maxAttempts=8
                recovery.verification.retryDelayMillis=500
                recovery.verification.timeoutMillis=20000

                # Circuit breaker
                circuitBreaker.failureThreshold=5
                circuitBreaker.openDurationMillis=60000

                # Retry
                retry.maxAttempts=5
                retry.initialDelayMillis=200
                retry.maxDelayMillis=5000
                retry.multiplier=3

                # Logging
                logging.eventStoreCapacity=5000
                """);

        PhoenixConfiguration configuration =
                loader.load(file);

        assertEquals(
                Duration.ofSeconds(30),
                configuration.monitoring().heartbeatTimeout()
        );

        assertEquals(
                Duration.ofSeconds(10),
                configuration.monitoring().monitoringInterval()
        );

        assertEquals(
                Duration.ofSeconds(3),
                configuration.monitoring().healthCheckTimeout()
        );

        assertEquals(
                8,
                configuration.verification().maxAttempts()
        );

        assertEquals(
                Duration.ofMillis(500),
                configuration.verification().retryDelay()
        );

        assertEquals(
                Duration.ofSeconds(20),
                configuration.verification().verificationTimeout()
        );

        assertEquals(
                5,
                configuration.circuitBreaker().failureThreshold()
        );

        assertEquals(
                Duration.ofSeconds(60),
                configuration.circuitBreaker().openDuration()
        );

        assertEquals(
                5,
                configuration.retry().maxAttempts()
        );

        assertEquals(
                Duration.ofMillis(200),
                configuration.retry().initialDelay()
        );

        assertEquals(
                Duration.ofSeconds(5),
                configuration.retry().maxDelay()
        );

        assertEquals(
                3,
                configuration.retry().multiplier()
        );

        assertEquals(
                5000,
                configuration.logging().eventStoreCapacity()
        );
    }

    @Test
    void shouldTrimNumericValues() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts",
                "  5  "
        );

        properties.setProperty(
                "retry.initialDelayMillis",
                "  200  "
        );

        var retry = loader.load(properties).retry();

        assertEquals(5, retry.maxAttempts());

        assertEquals(
                Duration.ofMillis(200),
                retry.initialDelay()
        );
    }

    @Test
    void shouldRejectUnknownConfigurationKey() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maximumAttempts",
                "5"
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> loader.load(properties)
                );

        assertTrue(
                exception.getMessage()
                        .contains("retry.maximumAttempts")
        );
    }

    @Test
    void shouldRejectInvalidInteger() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts",
                "abc"
        );

        IllegalArgumentException exception =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> loader.load(properties)
                );

        assertTrue(
                exception.getMessage()
                        .contains("retry.maxAttempts")
        );
    }

    @Test
    void shouldRejectInvalidDuration() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis",
                "fifteen seconds"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectBlankNumericValue() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts",
                " "
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectIntegerOverflow() {

        Properties properties = new Properties();

        properties.setProperty(
                "logging.eventStoreCapacity",
                "2147483648"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectDurationOverflow() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.verification.timeoutMillis",
                String.valueOf(Long.MAX_VALUE)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectNegativeDuration() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis",
                "-1000"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectInvalidRetryAttempts() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts",
                "0"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectInvalidMonitoringRelationship() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis",
                "5000"
        );

        properties.setProperty(
                "monitoring.intervalMillis",
                "10000"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectInvalidBackoffRelationship() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.initialDelayMillis",
                "5000"
        );

        properties.setProperty(
                "retry.maxDelayMillis",
                "1000"
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectMissingConfigurationFile() {

        Path file = temporaryDirectory.resolve(
                "missing.properties"
        );

        assertThrows(
                IOException.class,
                () -> loader.load(file)
        );
    }

    @Test
    void shouldRejectNonStringProperties() {

        Properties properties = new Properties();

        properties.put("retry.maxAttempts", 5);

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldRejectNullConfigurationSources() {

        assertThrows(
                NullPointerException.class,
                () -> loader.load((Path) null)
        );

        assertThrows(
                NullPointerException.class,
                () -> loader.load((Properties) null)
        );
    }

    @Test
    void shouldPreserveLoadedConfigurationAfterPropertyChanges() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts",
                "5"
        );

        PhoenixConfiguration first =
                loader.load(properties);

        properties.setProperty(
                "retry.maxAttempts",
                "10"
        );

        PhoenixConfiguration second =
                loader.load(properties);

        assertEquals(5, first.retry().maxAttempts());

        assertEquals(10, second.retry().maxAttempts());
    }
}
