package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
class HttpHealthProbeTest {

    @Test
    void shouldReturnHealthyForSuccessfulHealthEndpoint()
            throws IOException {

        HttpServer server =
                HttpServer.create(new InetSocketAddress(0), 0);

        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });

        server.start();

        try {

            int port = server.getAddress().getPort();

            ServiceInstance service = new ServiceInstance(
                    "test-1",
                    "test-service",
                    "localhost",
                    port
            );

            HttpHealthProbe probe =
                    new HttpHealthProbe(Duration.ofSeconds(2));

            boolean healthy = probe.isHealthy(service);

            assertTrue(healthy);

        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldReturnUnhealthyForFailedHealthEndpoint()
            throws IOException {

        HttpServer server =
                HttpServer.create(new InetSocketAddress(0), 0);

        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });

        server.start();

        try {

            int port = server.getAddress().getPort();

            ServiceInstance service = new ServiceInstance(
                    "test-2",
                    "failing-service",
                    "localhost",
                    port
            );

            HttpHealthProbe probe =
                    new HttpHealthProbe(Duration.ofSeconds(2));

            boolean healthy = probe.isHealthy(service);

            assertFalse(healthy);

        } finally {
            server.stop(0);
        }
    }

    @Test
    void shouldReturnUnhealthyWhenServiceIsUnreachable()
            throws IOException {

        HttpServer server =
                HttpServer.create(new InetSocketAddress(0), 0);

        int unusedPort = server.getAddress().getPort();

        // Stop the server so nothing is listening on this port
        server.stop(0);

        ServiceInstance service = new ServiceInstance(
                "test-3",
                "unreachable-service",
                "localhost",
                unusedPort
        );

        HttpHealthProbe probe =
                new HttpHealthProbe(Duration.ofMillis(500));

        boolean healthy = probe.isHealthy(service);

        assertFalse(healthy);
    }


}