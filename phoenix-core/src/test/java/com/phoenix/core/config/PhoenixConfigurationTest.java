
package com.phoenix.core.config;

import com.phoenix.core.recovery.HealthVerificationPolicy;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class PhoenixConfigurationTest {

    @Test
    void shouldCreateDefaultConfiguration() {

        PhoenixConfiguration configuration =
                PhoenixConfiguration.defaults();

        assertNotNull(configuration.monitoring());
        assertNotNull(configuration.verification());
        assertNotNull(configuration.circuitBreaker());
        assertNotNull(configuration.retry());
        assertNotNull(configuration.logging());
    }

    @Test
    void shouldProvideDefaultMonitoringValues() {

        MonitoringConfiguration configuration =
                MonitoringConfiguration.defaults();

        assertEquals(
                Duration.ofSeconds(15),
                configuration.heartbeatTimeout()
        );

        assertEquals(
                Duration.ofSeconds(5),
                configuration.monitoringInterval()
        );

        assertEquals(
                Duration.ofSeconds(2),
                configuration.healthCheckTimeout()
        );
    }

    @Test
    void shouldProvideDefaultVerificationValues() {

        HealthVerificationPolicy policy =
                PhoenixConfiguration.defaults()
                        .verification();

        assertEquals(5, policy.maxAttempts());

        assertEquals(
                Duration.ofSeconds(1),
                policy.retryDelay()
        );

        assertEquals(
                Duration.ofSeconds(15),
                policy.verificationTimeout()
        );
    }

    @Test
    void shouldProvideDefaultCircuitBreakerValues() {

        CircuitBreakerConfiguration configuration =
                PhoenixConfiguration.defaults()
                        .circuitBreaker();

        assertEquals(
                3,
                configuration.failureThreshold()
        );

        assertEquals(
                Duration.ofSeconds(30),
                configuration.openDuration()
        );
    }

    @Test
    void shouldProvideDefaultRetryValues() {

        ExponentialBackoffPolicy policy =
                PhoenixConfiguration.defaults().retry();

        assertEquals(3, policy.maxAttempts());

        assertEquals(
                Duration.ofMillis(100),
                policy.initialDelay()
        );

        assertEquals(
                Duration.ofSeconds(2),
                policy.maxDelay()
        );

        assertEquals(2, policy.multiplier());
    }

    @Test
    void shouldProvideDefaultLoggingCapacity() {

        assertEquals(
                10_000,
                LoggingConfiguration.defaults()
                        .eventStoreCapacity()
        );
    }

    @Test
    void shouldAcceptCustomConfiguration() {

        MonitoringConfiguration monitoring =
                new MonitoringConfiguration(
                        Duration.ofSeconds(30),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(3)
                );

        HealthVerificationPolicy verification =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofMillis(500),
                        Duration.ofSeconds(10)
                );

        CircuitBreakerConfiguration circuitBreaker =
                new CircuitBreakerConfiguration(
                        5,
                        Duration.ofSeconds(60)
                );

        ExponentialBackoffPolicy retry =
                new ExponentialBackoffPolicy(
                        4,
                        Duration.ofMillis(200),
                        Duration.ofSeconds(5),
                        2
                );

        LoggingConfiguration logging =
                new LoggingConfiguration(5000);

        PhoenixConfiguration configuration =
                new PhoenixConfiguration(
                        monitoring,
                        verification,
                        circuitBreaker,
                        retry,
                        logging
                );

        assertSame(monitoring, configuration.monitoring());
        assertSame(verification, configuration.verification());
        assertSame(circuitBreaker, configuration.circuitBreaker());
        assertSame(retry, configuration.retry());
        assertSame(logging, configuration.logging());
    }

    @Test
    void shouldRejectZeroHeartbeatTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ZERO,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNegativeHeartbeatTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(-1),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectSubMillisecondHeartbeatTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofNanos(500),
                        Duration.ofNanos(100),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectZeroMonitoringInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(10),
                        Duration.ZERO,
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNegativeMonitoringInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(-1),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectMonitoringIntervalAboveHeartbeatTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldAcceptEqualMonitoringIntervalAndHeartbeatTimeout() {

        assertDoesNotThrow(
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectZeroHealthCheckTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(2),
                        Duration.ZERO
                )
        );
    }

    @Test
    void shouldRejectNegativeHealthCheckTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(-1)
                )
        );
    }

    @Test
    void shouldRejectDurationOverflow() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new MonitoringConfiguration(
                        Duration.ofSeconds(Long.MAX_VALUE),
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNullMonitoringDurations() {

        Duration duration = Duration.ofSeconds(5);

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringConfiguration(
                        null,
                        duration,
                        duration
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringConfiguration(
                        duration,
                        null,
                        duration
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new MonitoringConfiguration(
                        duration,
                        duration,
                        null
                )
        );
    }

    @Test
    void shouldRejectInvalidLoggingCapacity() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new LoggingConfiguration(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new LoggingConfiguration(-1)
        );
    }

    @Test
    void shouldAcceptMinimumLoggingCapacity() {

        assertEquals(
                1,
                new LoggingConfiguration(1)
                        .eventStoreCapacity()
        );
    }

    @Test
    void shouldRejectNullConfigurationComponents() {

        PhoenixConfiguration defaults =
                PhoenixConfiguration.defaults();

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        null,
                        defaults.verification(),
                        defaults.circuitBreaker(),
                        defaults.retry(),
                        defaults.logging()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        defaults.monitoring(),
                        null,
                        defaults.circuitBreaker(),
                        defaults.retry(),
                        defaults.logging()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        defaults.monitoring(),
                        defaults.verification(),
                        null,
                        defaults.retry(),
                        defaults.logging()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        defaults.monitoring(),
                        defaults.verification(),
                        defaults.circuitBreaker(),
                        null,
                        defaults.logging()
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new PhoenixConfiguration(
                        defaults.monitoring(),
                        defaults.verification(),
                        defaults.circuitBreaker(),
                        defaults.retry(),
                        null
                )
        );
    }
}
