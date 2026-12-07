
package com.phoenix.demo;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class DemoService implements AutoCloseable {

    private final String serviceId;
    private final String serviceName;

    private final HttpServer server;
    private final ExecutorService executor;

    private final FailureInjector failureInjector =
            new FailureInjector();

    private final AtomicLong totalRequests =
            new AtomicLong();

    private final AtomicLong successfulRequests =
            new AtomicLong();

    private final AtomicLong failedRequests =
            new AtomicLong();

    private final AtomicLong healthCheckRequests =
            new AtomicLong();

    private volatile boolean running;
    private volatile boolean closed;

    private volatile long startedAtNanos;

    public DemoService(
            String serviceId,
            String serviceName,
            int port)
            throws IOException {

        this.serviceId = validateIdentifier(serviceId);
        this.serviceName = validateIdentifier(serviceName);

        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException(
                    "Invalid service port"
            );
        }

        this.server = HttpServer.create(
                new InetSocketAddress("127.0.0.1", port),
                0
        );

        this.executor = Executors.newVirtualThreadPerTaskExecutor();

        server.setExecutor(executor);

        initializeEndpoints();
    }

    private String validateIdentifier(String value) {

        Objects.requireNonNull(value);

        if (!value.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException(
                    "Invalid service identifier"
            );
        }

        return value;
    }

    private void initializeEndpoints() {

        server.createContext(
                "/health",
                this::handleHealth
        );

        server.createContext(
                "/service",
                this::handleService
        );

        server.createContext(
                "/info",
                this::handleInformation
        );

        server.createContext(
                "/metrics",
                this::handleMetrics
        );

        server.createContext(
                "/failure",
                this::handleFailureControl
        );
    }

    public synchronized boolean start() {

        if (closed) {
            throw new IllegalStateException(
                    "Service is closed"
            );
        }

        if (running) {
            return false;
        }

        startedAtNanos = System.nanoTime();

        server.start();

        running = true;

        return true;
    }

    private void handleHealth(HttpExchange exchange)
            throws IOException {

        if (!validateGetRequest(exchange, "/health")) {
            return;
        }

        healthCheckRequests.incrementAndGet();

        try {

            int status =
                    failureInjector.evaluateHealthRequest();

            sendResponse(
                    exchange,
                    status,
                    status == 200 ? "UP" : "DOWN",
                    "text/plain"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            exchange.close();
        }
    }

    private void handleService(HttpExchange exchange)
            throws IOException {

        if (!validateGetRequest(exchange, "/service")) {
            return;
        }

        totalRequests.incrementAndGet();

        boolean successful = false;

        try {

            int status =
                    failureInjector.evaluateApplicationRequest();

            String response = """
                    {
                      "serviceId": "%s",
                      "serviceName": "%s",
                      "status": "%s",
                      "processId": %d
                    }
                    """.formatted(
                    serviceId,
                    serviceName,
                    status == 200 ? "SUCCESS" : "FAILURE",
                    getProcessId()
            );

            sendResponse(
                    exchange,
                    status,
                    response,
                    "application/json"
            );

            successful = status == 200;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            exchange.close();

        } finally {

            if (successful) {
                successfulRequests.incrementAndGet();
            } else {
                failedRequests.incrementAndGet();
            }
        }
    }

    private void handleInformation(HttpExchange exchange)
            throws IOException {

        if (!validateGetRequest(exchange, "/info")) {
            return;
        }

        String response = """
                {
                  "serviceId": "%s",
                  "serviceName": "%s",
                  "host": "127.0.0.1",
                  "port": %d,
                  "processId": %d,
                  "uptimeMillis": %d,
                  "failureMode": "%s"
                }
                """.formatted(
                serviceId,
                serviceName,
                getPort(),
                getProcessId(),
                getUptimeMillis(),
                failureInjector.getMode()
        );

        sendResponse(
                exchange,
                200,
                response,
                "application/json"
        );
    }

    private void handleMetrics(HttpExchange exchange)
            throws IOException {

        if (!validateGetRequest(exchange, "/metrics")) {
            return;
        }

        DemoServiceStatistics statistics =
                getStatistics();

        String response = """
                {
                  "totalRequests": %d,
                  "successfulRequests": %d,
                  "failedRequests": %d,
                  "healthCheckRequests": %d,
                  "uptimeMillis": %d,
                  "successRate": %.4f,
                  "failureRate": %.4f
                }
                """.formatted(
                statistics.totalRequests(),
                statistics.successfulRequests(),
                statistics.failedRequests(),
                statistics.healthCheckRequests(),
                statistics.uptimeMillis(),
                statistics.successRate(),
                statistics.failureRate()
        );

        sendResponse(
                exchange,
                200,
                response,
                "application/json"
        );
    }

    private void handleFailureControl(HttpExchange exchange)
            throws IOException {

        if (!"/failure".equals(
                exchange.getRequestURI().getPath())) {

            sendResponse(
                    exchange,
                    404,
                    "Not Found",
                    "text/plain"
            );

            return;
        }

        String method = exchange.getRequestMethod();

        if ("GET".equals(method)) {

            sendFailureConfiguration(exchange);

            return;
        }

        if (!"POST".equals(method)) {

            exchange.getResponseHeaders()
                    .set("Allow", "GET, POST");

            sendResponse(
                    exchange,
                    405,
                    "Method Not Allowed",
                    "text/plain"
            );

            return;
        }

        try {

            Map<String, String> parameters =
                    parseQuery(
                            exchange.getRequestURI()
                                    .getRawQuery()
                    );

            String modeValue = parameters.get("mode");

            if (modeValue == null || modeValue.isBlank()) {

                throw new IllegalArgumentException(
                        "Failure mode is required"
                );
            }

            FailureMode mode = FailureMode.valueOf(
                    modeValue.toUpperCase(Locale.ROOT)
            );

            long delayMillis = Long.parseLong(
                    parameters.getOrDefault(
                            "delayMillis",
                            "0"
                    )
            );

            FailureConfiguration configuration =
                    new FailureConfiguration(
                            mode,
                            delayMillis
                    );

            failureInjector.configure(configuration);

        } catch (IllegalArgumentException exception) {

            sendResponse(
                    exchange,
                    400,
                    "Invalid failure configuration",
                    "text/plain"
            );

            return;
        }

        sendFailureConfiguration(exchange);
    }

    private void sendFailureConfiguration(
            HttpExchange exchange)
            throws IOException {

        FailureConfiguration configuration =
                failureInjector.getConfiguration();

        String response = """
                {
                  "serviceId": "%s",
                  "mode": "%s",
                  "delayMillis": %d
                }
                """.formatted(
                serviceId,
                configuration.mode(),
                configuration.delayMillis()
        );

        sendResponse(
                exchange,
                200,
                response,
                "application/json"
        );
    }

    private Map<String, String> parseQuery(String query) {

        Map<String, String> parameters =
                new HashMap<>();

        if (query == null || query.isBlank()) {
            return parameters;
        }

        for (String parameter : query.split("&", -1)) {

            String[] parts = parameter.split("=", 2);

            if (parts.length != 2) {

                throw new IllegalArgumentException(
                        "Invalid query parameter"
                );
            }

            String key = URLDecoder.decode(
                    parts[0],
                    StandardCharsets.UTF_8
            );

            String value = URLDecoder.decode(
                    parts[1],
                    StandardCharsets.UTF_8
            );

            if (!"mode".equals(key)
                    && !"delayMillis".equals(key)) {

                throw new IllegalArgumentException(
                        "Unsupported query parameter"
                );
            }

            if (parameters.putIfAbsent(key, value) != null) {

                throw new IllegalArgumentException(
                        "Duplicate query parameter"
                );
            }
        }

        return parameters;
    }

    private boolean validateGetRequest(
            HttpExchange exchange,
            String expectedPath)
            throws IOException {

        if (!expectedPath.equals(
                exchange.getRequestURI().getPath())) {

            sendResponse(
                    exchange,
                    404,
                    "Not Found",
                    "text/plain"
            );

            return false;
        }

        if (!"GET".equals(exchange.getRequestMethod())) {

            exchange.getResponseHeaders()
                    .set("Allow", "GET");

            sendResponse(
                    exchange,
                    405,
                    "Method Not Allowed",
                    "text/plain"
            );

            return false;
        }

        return true;
    }

    private void sendResponse(
            HttpExchange exchange,
            int statusCode,
            String response,
            String contentType)
            throws IOException {

        byte[] bytes =
                response.getBytes(StandardCharsets.UTF_8);

        try {

            exchange.getResponseHeaders().set(
                    "Content-Type",
                    contentType + "; charset=UTF-8"
            );

            exchange.sendResponseHeaders(
                    statusCode,
                    bytes.length
            );

            exchange.getResponseBody().write(bytes);

        } finally {

            exchange.close();
        }
    }

    public FailureConfiguration getFailureConfiguration() {

        return failureInjector.getConfiguration();
    }

    public void configureFailure(
            FailureConfiguration configuration) {

        failureInjector.configure(configuration);
    }

    public void resetFailure() {

        failureInjector.reset();
    }

    public DemoServiceStatistics getStatistics() {

        return new DemoServiceStatistics(
                totalRequests.get(),
                successfulRequests.get(),
                failedRequests.get(),
                healthCheckRequests.get(),
                getUptimeMillis()
        );
    }

    public String getServiceId() {
        return serviceId;
    }

    public String getServiceName() {
        return serviceName;
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public long getProcessId() {
        return ProcessHandle.current().pid();
    }

    public long getUptimeMillis() {

        if (!running) {
            return 0;
        }

        return TimeUnit.NANOSECONDS.toMillis(
                System.nanoTime() - startedAtNanos
        );
    }

    public boolean isRunning() {
        return running && !closed;
    }

    @Override
    public synchronized void close() {

        if (closed) {
            return;
        }

        closed = true;
        running = false;

        server.stop(0);

        executor.shutdownNow();
    }
}
