
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class HttpReroutingIntegrationTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final RecoveryEngine recoveryEngine =
            new RecoveryEngine();

    private final InMemoryServiceRerouter rerouter =
            new InMemoryServiceRerouter(registry);

    private final HttpClient httpClient =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2))
                    .build();

    private HttpServer startServer(String responseBody)
            throws IOException {

        HttpServer server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", 0),
                0
        );

        server.createContext("/payment", exchange -> {

            byte[] response = responseBody.getBytes(
                    StandardCharsets.UTF_8
            );

            try {
                exchange.sendResponseHeaders(
                        200,
                        response.length
                );

                exchange.getResponseBody().write(response);

            } finally {
                exchange.close();
            }
        });

        server.start();

        return server;
    }

    private ServiceInstance registerService(
            String serviceId,
            HttpServer server) {

        ServiceInstance service = new ServiceInstance(
                serviceId,
                "payment-service",
                "127.0.0.1",
                server.getAddress().getPort()
        );

        service.setStatus(ServiceStatus.HEALTHY);

        registry.register(service);

        return service;
    }

    private HttpResponse<String> sendRequest(
            ServiceInstance service)
            throws IOException, InterruptedException {

        URI uri = URI.create(
                "http://"
                        + service.getHost()
                        + ":"
                        + service.getPort()
                        + "/payment"
        );

        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(3))
                .GET()
                .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    @Test
    void shouldRedirectHttpRequestAfterServiceFailure()
            throws Exception {

        HttpServer primaryServer = startServer("payment-1");
        HttpServer backupServer = null;

        try {

            backupServer = startServer("payment-2");

            ServiceInstance primary = registerService(
                    "payment-1",
                    primaryServer
            );

            ServiceInstance backup = registerService(
                    "payment-2",
                    backupServer
            );

            recoveryEngine.registerStrategy(
                    FailureType.NETWORK,
                    new ReroutingRecoveryStrategy(
                            new HealthyInstanceSelector(registry),
                            rerouter
                    )
            );

            // Verify the primary service is initially available.

            HttpResponse<String> initialResponse =
                    sendRequest(primary);

            assertEquals(200, initialResponse.statusCode());
            assertEquals("payment-1", initialResponse.body());

            // Inject a real service failure.

            primaryServer.stop(0);

            assertThrows(
                    IOException.class,
                    () -> sendRequest(primary)
            );

            primary.updateHealthStatus(
                    ServiceStatus.UNHEALTHY
            );

            // Trigger Phoenix recovery.

            FailureEvent failureEvent = new FailureEvent(
                    "payment-1",
                    FailureType.NETWORK,
                    "HTTP connection failed"
            );

            RecoveryResult recoveryResult =
                    recoveryEngine.recover(failureEvent);

            assertEquals(
                    RecoveryStatus.SUCCEEDED,
                    recoveryResult.status()
            );

            // Resolve the replacement using Phoenix.

            ServiceInstance resolvedService =
                    rerouter.resolveAlternative("payment-1")
                            .orElseThrow();

            assertSame(backup, resolvedService);

            // Send a real HTTP request to the replacement.

            HttpResponse<String> recoveredResponse =
                    sendRequest(resolvedService);

            assertEquals(
                    200,
                    recoveredResponse.statusCode()
            );

            assertEquals(
                    "payment-2",
                    recoveredResponse.body()
            );

            assertEquals(
                    ServiceStatus.UNHEALTHY,
                    primary.getStatus()
            );

            assertEquals(
                    ServiceStatus.HEALTHY,
                    backup.getStatus()
            );

            assertEquals(1, rerouter.size());

        } finally {

            primaryServer.stop(0);

            if (backupServer != null) {
                backupServer.stop(0);
            }

            httpClient.close();
        }
    }
}
