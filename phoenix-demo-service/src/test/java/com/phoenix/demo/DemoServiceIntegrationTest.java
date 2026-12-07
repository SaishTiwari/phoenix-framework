
package com.phoenix.demo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class DemoServiceIntegrationTest {

    private DemoService service;
    private HttpClient client;
    private String baseUrl;

    @BeforeEach
    void setUp() throws Exception {

        service = new DemoService(
                "payment-1",
                "payment",
                0
        );

        service.start();

        baseUrl = "http://127.0.0.1:"
                + service.getPort();

        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @AfterEach
    void tearDown() {

        if (service != null) {
            service.close();
        }

        if (client != null) {
            client.close();
        }
    }

    private HttpResponse<String> get(String path)
            throws Exception {

        return get(path, Duration.ofSeconds(5));
    }

    private HttpResponse<String> get(
            String path,
            Duration timeout)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(timeout)
                .GET()
                .build();

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> post(String path)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(5))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void configure(String parameters)
            throws Exception {

        assertEquals(
                200,
                post("/failure?" + parameters).statusCode()
        );
    }

    @Test
    void shouldStartSuccessfully() {

        assertTrue(service.isRunning());
        assertTrue(service.getPort() > 0);
    }

    @Test
    void shouldRejectDuplicateStart() {

        assertFalse(service.start());
    }

    @Test
    void shouldReturnHealthyResponse()
            throws Exception {

        HttpResponse<String> response = get("/health");

        assertEquals(200, response.statusCode());
        assertEquals("UP", response.body());
    }

    @Test
    void shouldReturnSuccessfulApplicationResponse()
            throws Exception {

        HttpResponse<String> response = get("/service");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("SUCCESS"));
        assertTrue(response.body().contains("payment-1"));
    }

    @Test
    void shouldExposeServiceInformation()
            throws Exception {

        HttpResponse<String> response = get("/info");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("payment-1"));

        assertTrue(
                response.body().contains(
                        Long.toString(service.getProcessId())
                )
        );
    }

    @Test
    void shouldExposeInitialMetrics()
            throws Exception {

        assertEquals(200, get("/metrics").statusCode());

        DemoServiceStatistics statistics =
                service.getStatistics();

        assertEquals(0, statistics.totalRequests());
        assertEquals(0, statistics.successfulRequests());
        assertEquals(0, statistics.failedRequests());
    }

    @Test
    void shouldExposeNormalFailureConfiguration()
            throws Exception {

        HttpResponse<String> response = get("/failure");

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("NORMAL"));
    }

    @Test
    void shouldSimulateUnavailableHealthEndpoint()
            throws Exception {

        configure("mode=UNAVAILABLE");

        HttpResponse<String> response = get("/health");

        assertEquals(503, response.statusCode());
        assertEquals("DOWN", response.body());
    }

    @Test
    void shouldSimulateUnavailableApplication()
            throws Exception {

        configure("mode=UNAVAILABLE");

        assertEquals(503, get("/service").statusCode());
    }

    @Test
    void shouldSimulateApplicationError()
            throws Exception {

        configure("mode=APPLICATION_ERROR");

        assertEquals(500, get("/service").statusCode());
    }

    @Test
    void shouldKeepHealthEndpointHealthyDuringApplicationError()
            throws Exception {

        configure("mode=APPLICATION_ERROR");

        assertEquals(200, get("/health").statusCode());
    }

    @Test
    void shouldSimulateHealthLatency()
            throws Exception {

        configure("mode=LATENCY&delayMillis=200");

        long start = System.nanoTime();

        assertEquals(200, get("/health").statusCode());

        long elapsed = System.nanoTime() - start;

        assertTrue(elapsed >= 200_000_000L);
    }

    @Test
    void shouldSimulateApplicationLatency()
            throws Exception {

        configure("mode=LATENCY&delayMillis=200");

        long start = System.nanoTime();

        assertEquals(200, get("/service").statusCode());

        long elapsed = System.nanoTime() - start;

        assertTrue(elapsed >= 200_000_000L);
    }

    @Test
    void shouldTriggerClientTimeout()
            throws Exception {

        configure("mode=LATENCY&delayMillis=2000");

        assertThrows(
                HttpTimeoutException.class,
                () -> get(
                        "/health",
                        Duration.ofMillis(200)
                )
        );
    }

    @Test
    void shouldRestoreNormalOperation()
            throws Exception {

        configure("mode=UNAVAILABLE");

        assertEquals(503, get("/health").statusCode());

        configure("mode=NORMAL");

        assertEquals(200, get("/health").statusCode());
        assertEquals(200, get("/service").statusCode());
    }

    @Test
    void shouldKeepControlEndpointAvailableDuringFailure()
            throws Exception {

        configure("mode=UNAVAILABLE");

        assertEquals(200, get("/failure").statusCode());
        assertEquals(200, get("/info").statusCode());
        assertEquals(200, get("/metrics").statusCode());
    }

    @Test
    void shouldRejectInvalidFailureMode()
            throws Exception {

        assertEquals(
                400,
                post("/failure?mode=INVALID").statusCode()
        );
    }

    @Test
    void shouldRejectMissingFailureMode()
            throws Exception {

        assertEquals(400, post("/failure").statusCode());
    }

    @Test
    void shouldRejectInvalidLatency()
            throws Exception {

        assertEquals(
                400,
                post("/failure?mode=LATENCY&delayMillis=-1")
                        .statusCode()
        );
    }

    @Test
    void shouldRejectExcessiveLatency()
            throws Exception {

        assertEquals(
                400,
                post("/failure?mode=LATENCY&delayMillis=30001")
                        .statusCode()
        );
    }

    @Test
    void shouldRejectDuplicateParameters()
            throws Exception {

        assertEquals(
                400,
                post("/failure?mode=NORMAL&mode=UNAVAILABLE")
                        .statusCode()
        );
    }

    @Test
    void shouldRejectUnknownParameters()
            throws Exception {

        assertEquals(
                400,
                post("/failure?mode=NORMAL&unknown=value")
                        .statusCode()
        );
    }

    @Test
    void shouldPreserveConfigurationAfterInvalidRequest()
            throws Exception {

        configure("mode=UNAVAILABLE");

        assertEquals(
                400,
                post("/failure?mode=INVALID").statusCode()
        );

        assertEquals(
                FailureMode.UNAVAILABLE,
                service.getFailureConfiguration().mode()
        );
    }

    @Test
    void shouldRejectUnsupportedHttpMethod()
            throws Exception {

        assertEquals(405, post("/health").statusCode());
    }

    @Test
    void shouldRejectUnknownEndpoint()
            throws Exception {

        assertEquals(404, get("/unknown").statusCode());
    }

    @Test
    void shouldRejectInvalidEndpointSuffix()
            throws Exception {

        assertEquals(
                404,
                get("/health/invalid").statusCode()
        );
    }

    @Test
    void shouldTrackSuccessfulAndFailedRequests()
            throws Exception {

        assertEquals(200, get("/service").statusCode());

        configure("mode=APPLICATION_ERROR");

        assertEquals(500, get("/service").statusCode());

        configure("mode=UNAVAILABLE");

        assertEquals(503, get("/service").statusCode());

        long deadline = System.nanoTime()
                + Duration.ofSeconds(2).toNanos();

        DemoServiceStatistics statistics =
                service.getStatistics();

        while (statistics.successfulRequests()
                + statistics.failedRequests() < 3
                && System.nanoTime() < deadline) {

            Thread.sleep(10);

            statistics = service.getStatistics();
        }

        assertEquals(3, statistics.totalRequests());
        assertEquals(1, statistics.successfulRequests());
        assertEquals(2, statistics.failedRequests());

        assertEquals(
                1.0 / 3.0,
                statistics.successRate(),
                0.0001
        );

        assertEquals(
                2.0 / 3.0,
                statistics.failureRate(),
                0.0001
        );
    }

    @Test
    void shouldTrackHealthCheckRequests()
            throws Exception {

        get("/health");
        get("/health");
        get("/health");

        assertEquals(
                3,
                service.getStatistics().healthCheckRequests()
        );
    }

    @Test
    void shouldSupportIndependentServiceInstances()
            throws Exception {

        try (DemoService secondService =
                     new DemoService(
                             "payment-2",
                             "payment",
                             0
                     )) {

            secondService.start();

            configure("mode=UNAVAILABLE");

            assertEquals(
                    FailureMode.NORMAL,
                    secondService
                            .getFailureConfiguration()
                            .mode()
            );

            assertNotEquals(
                    service.getPort(),
                    secondService.getPort()
            );

            HttpRequest request =
                    HttpRequest.newBuilder()
                            .uri(URI.create(
                                    "http://127.0.0.1:"
                                            + secondService.getPort()
                                            + "/health"
                            ))
                            .timeout(Duration.ofSeconds(2))
                            .GET()
                            .build();

            assertEquals(
                    200,
                    client.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    ).statusCode()
            );
        }
    }

    @Test
    void shouldCloseServiceSuccessfully() {

        service.close();

        assertFalse(service.isRunning());
    }

    @Test
    void shouldSupportRepeatedClose() {

        service.close();

        assertDoesNotThrow(service::close);
    }

    @Test
    void shouldRejectStartAfterClose() {

        service.close();

        assertThrows(
                IllegalStateException.class,
                service::start
        );
    }
}
