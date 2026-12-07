
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.event.PhoenixEventType;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ResilientDemoClientTest {

    @TempDir
    Path temporaryDirectory;

    private PhoenixFramework framework;
    private DemoService primary;
    private DemoService secondary;
    private ResilientDemoClient client;

    @BeforeEach
    void setUp() throws Exception {

        Path configurationFile =
                temporaryDirectory.resolve("phoenix.properties");

        Files.writeString(configurationFile, """
                monitoring.heartbeatTimeoutMillis=2000
                monitoring.intervalMillis=100
                monitoring.healthCheckTimeoutMillis=500
                circuitBreaker.failureThreshold=3
                circuitBreaker.openDurationMillis=1000
                retry.maxAttempts=3
                retry.initialDelayMillis=20
                retry.maxDelayMillis=100
                retry.multiplier=2
                recovery.cooldownMillis=1000
                """);

        framework = PhoenixFramework.fromConfiguration(
                configurationFile
        );

        primary = new DemoService(
                "payment-1",
                "payment",
                0
        );

        secondary = new DemoService(
                "payment-2",
                "payment",
                0
        );

        primary.start();
        secondary.start();

        assertTrue(framework.registerService(
                "payment-1",
                "payment",
                "127.0.0.1",
                primary.getPort()
        ));

        assertTrue(framework.registerService(
                "payment-2",
                "payment",
                "127.0.0.1",
                secondary.getPort()
        ));

        client = new ResilientDemoClient(
                framework,
                Duration.ofMillis(500)
        );
    }

    @AfterEach
    void tearDown() {

        try {

            if (client != null) {
                client.close();
            }

        } finally {

            try {

                if (framework != null) {
                    framework.close();
                }

            } finally {

                try {

                    if (primary != null) {
                        primary.close();
                    }

                } finally {

                    if (secondary != null) {
                        secondary.close();
                    }
                }
            }
        }
    }

    @Test
    void shouldExecuteSuccessfulRequest()
            throws Exception {

        DemoHttpResponse response =
                client.execute("payment-1");

        assertEquals(200, response.statusCode());
        assertTrue(response.isSuccessful());
        assertTrue(response.body().contains("SUCCESS"));
    }

    @Test
    void shouldPreserveRequestedServiceIdentity()
            throws Exception {

        DemoHttpResponse response =
                client.execute("payment-1");

        assertEquals(
                "payment-1",
                response.requestedServiceId()
        );
    }

    @Test
    void shouldPreserveRespondingServiceIdentity()
            throws Exception {

        DemoHttpResponse response =
                client.execute("payment-2");

        assertEquals(
                "payment-2",
                response.respondingServiceId()
        );
    }

    @Test
    void shouldNotReportReroutingForDirectRequest()
            throws Exception {

        assertFalse(
                client.execute("payment-1").isRerouted()
        );
    }

    @Test
    void shouldMeasureRequestDuration()
            throws Exception {

        DemoHttpResponse response =
                client.execute("payment-1");

        assertFalse(response.duration().isNegative());
        assertFalse(response.duration().isZero());
    }

    @Test
    void shouldRejectUnknownService() {

        assertThrows(
                IllegalArgumentException.class,
                () -> client.execute("unknown-service")
        );
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> client.execute(null)
        );
    }

    @Test
    void shouldRetryApplicationErrors() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                3,
                primary.getStatistics().totalRequests()
        );
    }

    @Test
    void shouldRetryUnavailableService() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                3,
                primary.getStatistics().totalRequests()
        );
    }

    @Test
    void shouldPreserveHttpErrorDetails() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        DemoHttpException exception = assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(500, exception.getStatusCode());

        assertEquals(
                "payment-1",
                exception.getServiceId()
        );

        assertTrue(
                exception.getResponseBody().contains("FAILURE")
        );
    }

    @Test
    void shouldOpenCircuitBreakerAfterRepeatedFailures() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                CircuitBreakerState.OPEN,
                framework.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldRejectRequestsWhenCircuitIsOpen() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        long previousRequests =
                primary.getStatistics().totalRequests();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                previousRequests,
                primary.getStatistics().totalRequests()
        );
    }

    @Test
    void shouldRecoverCircuitBreakerAfterCooldown()
            throws Exception {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        primary.resetFailure();

        Thread.sleep(1200);

        DemoHttpResponse response =
                client.execute("payment-1");

        assertTrue(response.isSuccessful());

        assertEquals(
                CircuitBreakerState.CLOSED,
                framework.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldMaintainIndependentCircuitBreakers()
            throws Exception {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        DemoHttpResponse response =
                client.execute("payment-2");

        assertTrue(response.isSuccessful());

        assertEquals(
                CircuitBreakerState.CLOSED,
                framework.getCircuitBreakerState("payment-2")
                        .orElseThrow()
        );
    }

    @Test
    void shouldPublishRetryEvents() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                2,
                framework.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.RETRY_SCHEDULED
                        )
                        .size()
        );
    }

    @Test
    void shouldPublishCircuitBreakerOpenEvent() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR,
                        0
                )
        );

        assertThrows(
                DemoHttpException.class,
                () -> client.execute("payment-1")
        );

        assertFalse(
                framework.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.CIRCUIT_BREAKER_OPENED
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldHandleRequestTimeout() {

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.LATENCY,
                        2000
                )
        );

        assertThrows(
                java.net.http.HttpTimeoutException.class,
                () -> client.execute("payment-1")
        );

        assertEquals(
                CircuitBreakerState.OPEN,
                framework.getCircuitBreakerState("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldRerouteToHealthyAlternative()
            throws Exception {

        framework.start();

        awaitCondition(() ->
                framework.getServiceStatus("payment-1")
                        .orElseThrow() == ServiceStatus.HEALTHY
                        &&
                        framework.getServiceStatus("payment-2")
                                .orElseThrow() == ServiceStatus.HEALTHY
        );

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE,
                        0
                )
        );

        awaitCondition(() ->
                framework.resolveAlternative("payment-1")
                        .isPresent()
        );

        DemoHttpResponse response =
                client.execute("payment-1");

        assertTrue(response.isSuccessful());
        assertTrue(response.isRerouted());

        assertEquals(
                "payment-1",
                response.requestedServiceId()
        );

        assertEquals(
                "payment-2",
                response.respondingServiceId()
        );

        assertTrue(
                response.body().contains("payment-2")
        );
    }

    @Test
    void shouldPublishReroutingEvent()
            throws Exception {

        framework.start();

        awaitCondition(() ->
                framework.getServiceStatus("payment-1")
                        .orElseThrow() == ServiceStatus.HEALTHY
                        &&
                        framework.getServiceStatus("payment-2")
                                .orElseThrow() == ServiceStatus.HEALTHY
        );

        primary.configureFailure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE,
                        0
                )
        );

        awaitCondition(() ->
                !framework.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.SERVICE_REROUTED
                        )
                        .isEmpty()
        );

        assertTrue(
                client.execute("payment-1").isRerouted()
        );
    }

    @Test
    void shouldRejectZeroRequestTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResilientDemoClient(
                        framework,
                        Duration.ZERO
                )
        );
    }

    @Test
    void shouldRejectNegativeRequestTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ResilientDemoClient(
                        framework,
                        Duration.ofMillis(-1)
                )
        );
    }

    @Test
    void shouldExposeConfiguredRequestTimeout() {

        assertEquals(
                Duration.ofMillis(500),
                client.getRequestTimeout()
        );
    }

    @Test
    void shouldCloseClientSuccessfully() {

        client.close();

        assertTrue(client.isClosed());
    }

    @Test
    void shouldRejectRequestsAfterClose() {

        client.close();

        assertThrows(
                IllegalStateException.class,
                () -> client.execute("payment-1")
        );
    }

    @Test
    void shouldSupportRepeatedClose() {

        client.close();

        assertDoesNotThrow(client::close);
    }

    private void awaitCondition(
            java.util.function.BooleanSupplier condition)
            throws InterruptedException {

        long deadline = System.nanoTime()
                + Duration.ofSeconds(10).toNanos();

        while (System.nanoTime() < deadline) {

            if (condition.getAsBoolean()) {
                return;
            }

            Thread.sleep(50);
        }

        assertTrue(
                condition.getAsBoolean(),
                "Condition was not satisfied before timeout"
        );
    }
}
