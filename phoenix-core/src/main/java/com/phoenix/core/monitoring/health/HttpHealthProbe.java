package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class HttpHealthProbe implements HealthProbe {

    private final HttpClient httpClient;
    private final Duration requestTimeout;

    public HttpHealthProbe(Duration requestTimeout) {

        if (requestTimeout == null ||
                requestTimeout.isZero() ||
                requestTimeout.isNegative()) {

            throw new IllegalArgumentException(
                    "Request timeout must be greater than zero"
            );
        }

        this.requestTimeout = requestTimeout;

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .build();
    }

    @Override
    public boolean isHealthy(ServiceInstance service) {

        String healthUrl =
                "http://" + service.getHost()
                        + ":" + service.getPort()
                        + "/health";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(healthUrl))
                .timeout(requestTimeout)
                .GET()
                .build();

        try {

            HttpResponse<Void> response =
                    httpClient.send(
                            request,
                            HttpResponse.BodyHandlers.discarding()
                    );

            int statusCode = response.statusCode();

            return statusCode >= 200 && statusCode < 300;

        } catch (IOException | InterruptedException exception) {

            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            return false;
        }
    }
}