
package com.phoenix.core.resilience;

import com.phoenix.core.resilience.circuitbreaker.CircuitBreaker;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerConfiguration;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerRegistry;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.retry.ExponentialBackoffPolicy;
import com.phoenix.core.resilience.retry.RetryExecutor;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class HttpResilienceIntegrationTest {

    private HttpServer server;

    private HttpClient client;

    private URI serviceUri;

    private final AtomicBoolean serviceAvailable =
            new AtomicBoolean(true);

    private final AtomicInteger receivedRequests =
            new AtomicInteger();

    private final List<Duration> retryDelays =
            new ArrayList<>();

    private CircuitBreakerRegistry registry;

    private ResilientExecutor executor;

    @BeforeEach
    void setUp() throws IOException {

        server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.createContext("/payment", exchange -> {

            receivedRequests.incrementAndGet();

            boolean available = serviceAvailable.get();

            int statusCode = available ? 200 : 503;

            String response = available
                    ? "PAYMENT_SUCCESS"
                    : "SERVICE_UNAVAILABLE";

            byte[] body = response.getBytes(
                    StandardCharsets.UTF_8
            );

            try {

                exchange.sendResponseHeaders(
                        statusCode,
                        body.length
                );

                try (var output = exchange.getResponseBody()) {
                    output.write(body);
                }

            } finally {

                exchange.close();
            }
        });

        server.start();

        serviceUri = URI.create(
                "http://127.0.0.1:"
                        + server.getAddress().getPort()
                        + "/payment"
        );

        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();

        registry = new CircuitBreakerRegistry(
                new CircuitBreakerConfiguration(
                        3,
                        Duration.ofHours(1)
                )
        );

        RetryExecutor retryExecutor =
                new RetryExecutor(
                        new ExponentialBackoffPolicy(
                                5,
                                Duration.ofMillis(100),
                                Duration.ofSeconds(1),
                                2
                        ),
                        duration -> retryDelays.add(duration)
                );

        executor = new ResilientExecutor(
                registry,
                retryExecutor
        );
    }

    private String callPaymentService()
            throws IOException, InterruptedException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(serviceUri)
                .timeout(Duration.ofSeconds(3))
                .GET()
                .build();

        HttpResponse<String> response = client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() >= 500) {

            throw new IOException(
                    "Service returned HTTP "
                            + response.statusCode()
            );
        }

        return response.body();
    }

    private String executePaymentRequest()
            throws Exception {

        return executor.execute(
                "payment-1",
                this::callPaymentService,
                exception -> exception instanceof IOException,
                exception -> exception instanceof IOException
        );
    }

    private CircuitBreaker getBreaker() {

        return registry.getOrCreate("payment-1");
    }

    @Test
    void shouldExecuteSuccessfulHttpRequest()
            throws Exception {

        String response = executePaymentRequest();

        assertEquals("PAYMENT_SUCCESS", response);

        assertEquals(1, receivedRequests.get());

        assertEquals(
                CircuitBreakerState.CLOSED,
                getBreaker().getState()
        );

        assertTrue(retryDelays.isEmpty());
    }

    @Test
    void shouldOpenCircuitAfterRepeatedHttpFailures() {

        serviceAvailable.set(false);

        assertThrows(
                CircuitBreakerOpenException.class,
                this::executePaymentRequest
        );

        assertEquals(3, receivedRequests.get());

        assertEquals(
                CircuitBreakerState.OPEN,
                getBreaker().getState()
        );

        assertEquals(
                3,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                List.of(
                        Duration.ofMillis(100),
                        Duration.ofMillis(200),
                        Duration.ofMillis(400)
                ),
                retryDelays
        );
    }

    @Test
    void shouldPreventAdditionalHttpTrafficWhenOpen() {

        serviceAvailable.set(false);

        assertThrows(
                CircuitBreakerOpenException.class,
                this::executePaymentRequest
        );

        int requestsBeforeRejection =
                receivedRequests.get();

        int delaysBeforeRejection =
                retryDelays.size();

        for (int i = 0; i < 10; i++) {

            assertThrows(
                    CircuitBreakerOpenException.class,
                    this::executePaymentRequest
            );
        }

        assertEquals(
                requestsBeforeRejection,
                receivedRequests.get()
        );

        assertEquals(
                delaysBeforeRejection,
                retryDelays.size()
        );
    }

    @Test
    void shouldRecoverAfterTemporaryHttpFailure()
            throws Exception {

        serviceAvailable.set(false);

        AtomicInteger attempts = new AtomicInteger();

        String result = executor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 2) {
                        serviceAvailable.set(true);
                    }

                    return callPaymentService();
                },
                exception -> exception instanceof IOException,
                exception -> exception instanceof IOException
        );

        assertEquals("PAYMENT_SUCCESS", result);

        assertEquals(2, receivedRequests.get());

        assertEquals(
                CircuitBreakerState.CLOSED,
                getBreaker().getState()
        );

        assertEquals(
                0,
                getBreaker().getConsecutiveFailures()
        );

        assertEquals(
                List.of(Duration.ofMillis(100)),
                retryDelays
        );
    }

    @Test
    void shouldKeepCircuitOpenUntilCooldownExpires() {

        serviceAvailable.set(false);

        assertThrows(
                CircuitBreakerOpenException.class,
                this::executePaymentRequest
        );

        serviceAvailable.set(true);

        assertThrows(
                CircuitBreakerOpenException.class,
                this::executePaymentRequest
        );

        assertEquals(3, receivedRequests.get());

        assertEquals(
                CircuitBreakerState.OPEN,
                getBreaker().getState()
        );
    }

    @AfterEach
    void tearDown() {

        if (server != null) {
            server.stop(0);
        }

        if (client != null) {
            client.close();
        }
    }
}
