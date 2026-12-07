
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
import java.util.List;
import java.util.Objects;

public final class DemoOrchestrator implements AutoCloseable {

    private final PhoenixFramework framework;
    private final DemoTopology topology;
    private final DemoProcessFactory processFactory;
    private final HttpClient httpClient;

    private boolean started;
    private boolean closed;

    public DemoOrchestrator(
            PhoenixFramework framework,
            DemoTopology topology,
            DemoProcessFactory processFactory) {

        this.framework = Objects.requireNonNull(framework);
        this.topology = Objects.requireNonNull(topology);
        this.processFactory = Objects.requireNonNull(processFactory);

        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    public synchronized boolean start()
            throws InterruptedException {

        ensureOpen();

        if (started) {
            return false;
        }

        if (framework.isRunning()
                || framework.getRegisteredServiceCount() != 0) {

            throw new IllegalStateException(
                    "Orchestrator requires an unused framework"
            );
        }

        try {

            registerServices();
            startServices();
            awaitServiceAvailability(Duration.ofSeconds(20));

            if (!framework.start()) {

                throw new IllegalStateException(
                        "Unable to start Phoenix monitoring"
                );
            }

            awaitHealthyServices(Duration.ofSeconds(30));

            started = true;

            return true;

        } catch (InterruptedException exception) {

            closeAfterFailure(exception);

            Thread.currentThread().interrupt();

            throw exception;

        } catch (RuntimeException exception) {

            closeAfterFailure(exception);

            throw exception;
        }
    }

    private void registerServices() {

        for (DemoServiceDefinition service : topology.services()) {

            boolean registered = framework.registerManagedService(
                    service.serviceId(),
                    service.serviceName(),
                    service.host(),
                    service.port(),
                    processFactory.create(service)
            );

            if (!registered) {

                throw new IllegalStateException(
                        "Unable to register service: "
                                + service.serviceId()
                );
            }
        }
    }

    private void startServices() {

        for (DemoServiceDefinition service : topology.services()) {

            if (isEndpointReachable(service.healthUri())) {

                throw new IllegalStateException(
                        "Service port already occupied: "
                                + service.port()
                );
            }

            boolean launched = framework.startManagedService(
                    service.serviceId()
            );

            if (!launched) {

                throw new IllegalStateException(
                        "Unable to launch service: "
                                + service.serviceId()
                );
            }
        }
    }

    private void awaitServiceAvailability(Duration timeout)
            throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            boolean allAvailable = true;

            for (DemoServiceDefinition service : topology.services()) {

                boolean processRunning = framework
                        .getServiceInformation(service.serviceId())
                        .map(ServiceInformation::processRunning)
                        .orElse(false);

                if (!processRunning) {

                    throw new IllegalStateException(
                            "Service process terminated during startup: "
                                    + service.serviceId()
                    );
                }

                if (!isEndpointHealthy(service.healthUri())) {

                    allAvailable = false;
                }
            }

            if (allAvailable) {
                return;
            }

            Thread.sleep(100);
        }

        throw new IllegalStateException(
                "Timed out waiting for service availability"
        );
    }

    private void awaitHealthyServices(Duration timeout)
            throws InterruptedException {

        long deadline = System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            boolean allHealthy = topology.services()
                    .stream()
                    .allMatch(service ->
                            framework.getServiceStatus(
                                            service.serviceId()
                                    )
                                    .filter(status ->
                                            status == ServiceStatus.HEALTHY)
                                    .isPresent()
                    );

            if (allHealthy) {
                return;
            }

            Thread.sleep(100);
        }

        throw new IllegalStateException(
                "Timed out waiting for Phoenix health verification"
        );
    }

    private boolean isEndpointReachable(URI uri) {

        try {

            sendHealthRequest(uri);

            return true;

        } catch (IOException exception) {

            return false;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Endpoint check interrupted",
                    exception
            );
        }
    }

    private boolean isEndpointHealthy(URI uri)
            throws InterruptedException {

        try {

            HttpResponse<String> response =
                    sendHealthRequest(uri);

            return response.statusCode() == 200
                    && "UP".equals(response.body());

        } catch (IOException exception) {

            return false;
        }
    }

    private HttpResponse<String> sendHealthRequest(URI uri)
            throws IOException, InterruptedException {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(1))
                .GET()
                .build();

        return httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    public List<ServiceInformation> getServices() {

        return framework.getRegisteredServices();
    }

    public PhoenixFramework getFramework() {

        return framework;
    }

    public DemoTopology getTopology() {

        return topology;
    }

    public synchronized boolean isRunning() {

        return started
                && !closed
                && framework.isRunning();
    }

    public synchronized boolean isClosed() {

        return closed;
    }

    private void ensureOpen() {

        if (closed) {

            throw new IllegalStateException(
                    "Demo orchestrator is closed"
            );
        }
    }

    private void closeAfterFailure(Throwable original) {

        try {

            close();

        } catch (RuntimeException cleanupFailure) {

            original.addSuppressed(cleanupFailure);
        }
    }

    @Override
    public synchronized void close() {

        if (closed) {
            return;
        }

        started = false;

        try {

            framework.close();

        } finally {

            httpClient.close();
        }

        closed = true;
    }
}
