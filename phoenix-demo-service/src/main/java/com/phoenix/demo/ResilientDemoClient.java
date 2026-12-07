
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;
import com.phoenix.core.registry.ServiceInformation;
import com.phoenix.core.registry.ServiceStatus;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

public final class ResilientDemoClient implements AutoCloseable {

    private final PhoenixFramework framework;
    private final HttpClient httpClient;
    private final Duration requestTimeout;

    private volatile boolean closed;

    public ResilientDemoClient(
            PhoenixFramework framework,
            Duration requestTimeout) {

        this.framework = Objects.requireNonNull(framework);
        this.requestTimeout = Objects.requireNonNull(requestTimeout);

        if (requestTimeout.isZero()
                || requestTimeout.isNegative()) {

            throw new IllegalArgumentException(
                    "Request timeout must be positive"
            );
        }

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .build();
    }

    public DemoHttpResponse execute(String serviceId)
            throws Exception {

        ensureOpen();

        Objects.requireNonNull(serviceId);

        long startedAt = System.nanoTime();

        ServiceInformation requestedService =
                framework.getServiceInformation(serviceId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Unknown service: " + serviceId
                                )
                        );

        ServiceInformation targetService =
                resolveTarget(requestedService);

        return framework.executeResilient(
                targetService.serviceId(),

                () -> sendRequest(
                        serviceId,
                        targetService.serviceId(),
                        startedAt
                ),

                this::isRetryable,

                this::isFailure
        );
    }

    private ServiceInformation resolveTarget(
            ServiceInformation requestedService) {

        Optional<ServiceInformation> alternative =
                framework.resolveAlternative(
                        requestedService.serviceId()
                );

        if (alternative.isPresent()) {
            return alternative.get();
        }

        if (requestedService.status() == ServiceStatus.ISOLATED) {

            throw new IllegalStateException(
                    "Service is isolated and no alternative exists: "
                            + requestedService.serviceId()
            );
        }

        return requestedService;
    }

    private DemoHttpResponse sendRequest(
            String requestedServiceId,
            String respondingServiceId,
            long startedAt)
            throws IOException, InterruptedException {

        ensureOpen();

        ServiceInformation service =
                framework.getServiceInformation(respondingServiceId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Service is no longer registered: "
                                                + respondingServiceId
                                )
                        );

        URI uri = URI.create(
                "http://" + service.host()
                        + ":" + service.port()
                        + "/service"
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(requestTimeout)
                .GET()
                .build();

        HttpResponse<String> response;

        try {

            response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofString()
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw exception;
        }

        if (response.statusCode() < 200
                || response.statusCode() >= 300) {

            throw new DemoHttpException(
                    respondingServiceId,
                    response.statusCode(),
                    response.body()
            );
        }

        Duration duration = Duration.ofNanos(
                System.nanoTime() - startedAt
        );

        return new DemoHttpResponse(
                requestedServiceId,
                respondingServiceId,
                response.statusCode(),
                response.body(),
                duration
        );
    }

    private boolean isRetryable(Exception exception) {

        if (exception instanceof DemoHttpException httpException) {
            return httpException.isRetryable();
        }

        return exception instanceof IOException;
    }

    private boolean isFailure(Exception exception) {

        return isRetryable(exception);
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public boolean isClosed() {
        return closed;
    }

    private void ensureOpen() {

        if (closed) {
            throw new IllegalStateException(
                    "Resilient demo client is closed"
            );
        }
    }

    @Override
    public synchronized void close() {

        if (closed) {
            return;
        }

        closed = true;

        httpClient.close();
    }
}
