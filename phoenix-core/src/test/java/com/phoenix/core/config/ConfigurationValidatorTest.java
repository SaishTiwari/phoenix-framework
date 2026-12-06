
package com.phoenix.core.config;

import com.phoenix.core.recovery.HealthVerificationPolicy;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationValidatorTest {

    private PhoenixConfiguration createConfiguration(
            Duration healthCheckTimeout,
            int verificationAttempts,
            Duration verificationDelay,
            Duration verificationTimeout) {

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        return new PhoenixConfiguration(

                new MonitoringConfiguration(
                        Duration.ofSeconds(15),
                        Duration.ofSeconds(5),
                        healthCheckTimeout
                ),

                new HealthVerificationPolicy(
                        verificationAttempts,
                        verificationDelay,
                        verificationTimeout
                ),

                defaults.circuitBreaker(),
                defaults.retry(),
                defaults.logging()
        );
    }

    @Test
    void shouldAcceptDefaultConfiguration() {

        assertDoesNotThrow(
                () -> ConfigurationValidator.validate(
                        PhoenixConfiguration.defaults()
                )
        );
    }

    @Test
    void shouldAcceptValidCustomConfiguration() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(3),
                        5,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(20)
                );

        assertDoesNotThrow(
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectHealthCheckTimeoutAboveVerificationTimeout() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(20),
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldAcceptEqualHealthCheckAndVerificationTimeouts() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(5),
                        1,
                        Duration.ZERO,
                        Duration.ofSeconds(5)
                );

        assertDoesNotThrow(
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectRetryDelayAboveVerificationTimeout() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        3,
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(5)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectRetryDelayEqualToVerificationTimeout() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        3,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldAcceptZeroVerificationDelay() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        3,
                        Duration.ZERO,
                        Duration.ofSeconds(5)
                );

        assertDoesNotThrow(
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldAllowUnusedRetryDelayForSingleAttempt() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        1,
                        Duration.ofSeconds(20),
                        Duration.ofSeconds(5)
                );

        assertDoesNotThrow(
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectVerificationTimeoutOverflow() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(Long.MAX_VALUE)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectVerificationDelayOverflow() {

        PhoenixConfiguration configuration =
                createConfiguration(
                        Duration.ofSeconds(1),
                        1,
                        Duration.ofSeconds(Long.MAX_VALUE),
                        Duration.ofSeconds(5)
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> ConfigurationValidator.validate(
                        configuration
                )
        );
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> ConfigurationValidator.validate(null)
        );
    }

    @Test
    void shouldRejectInvalidCrossComponentProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.healthCheckTimeoutMillis",
                "20000"
        );

        properties.setProperty(
                "recovery.verification.timeoutMillis",
                "5000"
        );

        ConfigurationLoader loader =
                new ConfigurationLoader();

        assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(properties)
        );
    }

    @Test
    void shouldAcceptValidCrossComponentProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.healthCheckTimeoutMillis",
                "3000"
        );

        properties.setProperty(
                "recovery.verification.timeoutMillis",
                "20000"
        );

        ConfigurationLoader loader =
                new ConfigurationLoader();

        PhoenixConfiguration configuration =
                assertDoesNotThrow(
                        () -> loader.load(properties)
                );

        assertEquals(
                Duration.ofSeconds(3),
                configuration.monitoring()
                        .healthCheckTimeout()
        );

        assertEquals(
                Duration.ofSeconds(20),
                configuration.verification()
                        .verificationTimeout()
        );
    }
}
