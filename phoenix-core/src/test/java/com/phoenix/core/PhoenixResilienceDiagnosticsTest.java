
package com.phoenix.core;

import com.phoenix.core.config.ConfigurationLoader;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.monitoring.MonitoringStatistics;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.recovery.RecoveryStatistics;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class PhoenixResilienceDiagnosticsTest {

    private PhoenixFramework phoenix;

    @BeforeEach
    void setUp() {

        Properties properties = new Properties();

        properties.setProperty(
                "retry.maxAttempts", "3"
        );

        properties.setProperty(
                "retry.initialDelayMillis", "1"
        );

        properties.setProperty(
                "retry.maxDelayMillis", "4"
        );

        properties.setProperty(
                "circuitBreaker.failureThreshold", "3"
        );

        properties.setProperty(
                "circuitBreaker.openDurationMillis",
                "3600000"
        );

        properties.setProperty(
                "monitoring.intervalMillis", "20"
        );

        phoenix = new PhoenixFramework(
                new ConfigurationLoader()
                        .load(properties)
        );

        register("payment-1");
    }

    @AfterEach
    void tearDown() {

        phoenix.close();
    }

    private void register(String serviceId) {

        assertTrue(
                phoenix.registerService(
                        serviceId,
                        "payment",
                        "127.0.0.1",
                        8081
                )
        );
    }

    private void failRequest(String serviceId) {

        assertThrows(
                IOException.class,
                () -> phoenix.executeResilient(
                        serviceId,
                        () -> {

                            throw new IOException(
                                    "Controlled failure"
                            );
                        },
                        exception -> false,
                        exception -> true
                )
        );
    }

    @Test
    void shouldExecuteSuccessfulOperation()
            throws Exception {

        String result = phoenix.executeResilient(
                "payment-1",
                () -> "Payment accepted",
                exception -> true,
                exception -> true
        );

        assertEquals("Payment accepted", result);
    }

    @Test
    void shouldSupportGenericReturnTypes()
            throws Exception {

        Integer result = phoenix.executeResilient(
                "payment-1",
                () -> 42,
                exception -> false,
                exception -> true
        );

        assertEquals(42, result);
    }

    @Test
    void shouldRetryTemporaryFailure()
            throws Exception {

        AtomicInteger attempts =
                new AtomicInteger();

        String result = phoenix.executeResilient(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() < 3) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "Recovered";
                },
                exception ->
                        exception instanceof IOException,
                exception ->
                        exception instanceof IOException
        );

        assertEquals("Recovered", result);

        assertEquals(3, attempts.get());
    }

    @Test
    void shouldRespectMaximumRetryAttempts() {

        AtomicInteger attempts =
                new AtomicInteger();

        assertThrows(
                IOException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> {

                            attempts.incrementAndGet();

                            throw new IOException(
                                    "Persistent failure"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(3, attempts.get());
    }

    @Test
    void shouldRespectNonRetryableExceptions() {

        AtomicInteger attempts =
                new AtomicInteger();

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> {

                            attempts.incrementAndGet();

                            throw new IllegalArgumentException(
                                    "Invalid request"
                            );
                        },
                        exception -> false,
                        exception -> false
                )
        );

        assertEquals(1, attempts.get());

        assertEquals(
                0,
                phoenix.getConsecutiveFailures("payment-1")
        );
    }

    @Test
    void shouldPreserveOriginalException() {

        IOException original =
                new IOException("Original failure");

        IOException actual = assertThrows(
                IOException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> {

                            throw original;
                        },
                        exception -> false,
                        exception -> true
                )
        );

        assertSame(original, actual);
    }

    @Test
    void shouldExposeClosedCircuitAfterSuccess()
            throws Exception {

        phoenix.executeResilient(
                "payment-1",
                () -> "OK",
                exception -> false,
                exception -> true
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                phoenix.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldNotCreateCircuitBreakerDuringDiagnosticRead() {

        assertTrue(
                phoenix.getCircuitBreakerState("payment-1")
                        .isEmpty()
        );

        assertEquals(
                0,
                phoenix.getConsecutiveFailures("payment-1")
        );

        assertTrue(
                phoenix.getCircuitBreakerState("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldExposeConsecutiveFailures() {

        failRequest("payment-1");

        failRequest("payment-1");

        assertEquals(
                2,
                phoenix.getConsecutiveFailures("payment-1")
        );
    }

    @Test
    void shouldResetConsecutiveFailuresAfterSuccess()
            throws Exception {

        failRequest("payment-1");

        phoenix.executeResilient(
                "payment-1",
                () -> "OK",
                exception -> false,
                exception -> true
        );

        assertEquals(
                0,
                phoenix.getConsecutiveFailures("payment-1")
        );
    }

    @Test
    void shouldExposeOpenCircuitState() {

        failRequest("payment-1");
        failRequest("payment-1");
        failRequest("payment-1");

        assertEquals(
                CircuitBreakerState.OPEN,
                phoenix.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldRejectOperationWhenCircuitIsOpen() {

        failRequest("payment-1");
        failRequest("payment-1");
        failRequest("payment-1");

        AtomicInteger calls =
                new AtomicInteger();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> calls.incrementAndGet(),
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(0, calls.get());
    }

    @Test
    void shouldMaintainIndependentServiceCircuits()
            throws Exception {

        register("payment-2");

        failRequest("payment-1");
        failRequest("payment-1");
        failRequest("payment-1");

        String result = phoenix.executeResilient(
                "payment-2",
                () -> "Available",
                exception -> false,
                exception -> true
        );

        assertEquals("Available", result);

        assertEquals(
                CircuitBreakerState.OPEN,
                phoenix.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                phoenix.getCircuitBreakerState("payment-2")
                        .orElseThrow()
        );
    }

    @Test
    void shouldRejectUnregisteredServiceExecution() {

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.executeResilient(
                        "unknown",
                        () -> "OK",
                        exception -> false,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectIsolatedServiceExecution() {

        phoenix.registerManagedService(
                "payment-2",
                "payment",
                "127.0.0.1",
                8082,
                new ProcessConfiguration(
                        List.of("java", "-version"),
                        Path.of(".")
                )
        );

        AtomicInteger calls =
                new AtomicInteger();

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.executeResilient(
                        "payment-2",
                        () -> calls.incrementAndGet(),
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(0, calls.get());

        assertEquals(
                0,
                phoenix.getConsecutiveFailures("payment-2")
        );
    }

    @Test
    void shouldRejectExecutionAfterClose() {

        phoenix.close();

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> "OK",
                        exception -> false,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullOperation() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        null,
                        exception -> false,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullRetryCondition() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> "OK",
                        null,
                        exception -> true
                )
        );
    }

    @Test
    void shouldRejectNullFailureCondition() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.executeResilient(
                        "payment-1",
                        () -> "OK",
                        exception -> false,
                        null
                )
        );
    }

    @Test
    void shouldPreserveInterruptionDuringExecution() {

        try {

            Thread.currentThread().interrupt();

            assertThrows(
                    InterruptedException.class,
                    () -> phoenix.executeResilient(
                            "payment-1",
                            () -> "OK",
                            exception -> true,
                            exception -> true
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPublishCircuitBreakerEvents() {

        failRequest("payment-1");
        failRequest("payment-1");
        failRequest("payment-1");

        assertEquals(
                1,
                phoenix.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.CIRCUIT_BREAKER_OPENED
                        )
                        .size()
        );
    }

    @Test
    void shouldPublishRetryEvents()
            throws Exception {

        AtomicInteger attempts =
                new AtomicInteger();

        phoenix.executeResilient(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 1) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "OK";
                },
                exception -> true,
                exception -> true
        );

        assertEquals(
                1,
                phoenix.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.RETRY_SCHEDULED
                        )
                        .size()
        );

        assertEquals(
                1,
                phoenix.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.RETRY_SUCCEEDED
                        )
                        .size()
        );
    }

    @Test
    void shouldReturnEmptyAlternativeWithoutRerouting() {

        assertTrue(
                phoenix.resolveAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyAlternativeForUnknownService() {

        assertTrue(
                phoenix.resolveAlternative("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyInitialRecoveryStatistics() {

        assertEquals(
                RecoveryStatistics.empty(),
                phoenix.getRecoveryStatistics("payment-1")
        );
    }

    @Test
    void shouldReturnEmptyRecoveryStatisticsForUnknownService() {

        assertEquals(
                RecoveryStatistics.empty(),
                phoenix.getRecoveryStatistics("unknown")
        );
    }

    @Test
    void shouldExposeInitialRecoveryState() {

        assertFalse(
                phoenix.isRecoveryInProgress("payment-1")
        );

        assertFalse(
                phoenix.isRecoveryInCooldown("payment-1")
        );

        assertEquals(
                0,
                phoenix.getActiveRecoveryCount()
        );

        assertEquals(
                0,
                phoenix.getTrackedRecoveryServiceCount()
        );
    }

    @Test
    void shouldExposeInitialMonitoringStatistics() {

        MonitoringStatistics statistics =
                phoenix.getMonitoringStatistics();

        assertEquals(0, statistics.completedCycles());

        assertEquals(0, statistics.processedServices());

        assertEquals(0, statistics.detectedFailures());

        assertEquals(0, statistics.processingErrors());

        assertEquals(0, statistics.skippedCycles());

        assertFalse(statistics.running());

        assertFalse(statistics.cycleInProgress());
    }

    @Test
    void shouldExposeCompletedMonitoringCycles()
            throws Exception {

        assertTrue(
                phoenix.deregisterService("payment-1")
        );

        phoenix.start();

        long start = System.nanoTime();

        while (phoenix.getCompletedMonitoringCycles() < 2) {

            if (System.nanoTime() - start
                    >= 5_000_000_000L) {

                fail("Monitoring cycles did not complete");
            }

            Thread.sleep(10);
        }

        MonitoringStatistics statistics =
                phoenix.getMonitoringStatistics();

        assertTrue(statistics.completedCycles() >= 2);

        assertTrue(statistics.running());
    }

    @Test
    void shouldExposeEventEvictionCount() {

        Properties properties = new Properties();

        properties.setProperty(
                "logging.eventStoreCapacity", "2"
        );

        try (PhoenixFramework limited =
                     new PhoenixFramework(
                             new ConfigurationLoader()
                                     .load(properties)
                     )) {

            limited.registerService(
                    "service-1",
                    "service",
                    "localhost",
                    8081
            );

            limited.registerService(
                    "service-2",
                    "service",
                    "localhost",
                    8082
            );

            assertEquals(
                    1,
                    limited.getEvictedEventCount()
            );

            assertEquals(
                    2,
                    limited.getEventTimeline().size()
            );
        }
    }

    @Test
    void shouldAllowDiagnosticReadsAfterClose() {

        failRequest("payment-1");

        phoenix.close();

        assertEquals(
                1,
                phoenix.getConsecutiveFailures("payment-1")
        );

        assertFalse(
                phoenix.getMonitoringStatistics().running()
        );

        assertEquals(
                RecoveryStatistics.empty(),
                phoenix.getRecoveryStatistics("payment-1")
        );

        assertTrue(
                phoenix.getEventTimeline().size() > 0
        );
    }
}
