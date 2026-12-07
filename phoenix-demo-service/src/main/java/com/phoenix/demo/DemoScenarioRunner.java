
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.event.PhoenixEventType;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

public final class DemoScenarioRunner {

    private final Path configurationPath;

    public DemoScenarioRunner(Path configurationPath) {

        this.configurationPath =
                Objects.requireNonNull(configurationPath)
                        .toAbsolutePath()
                        .normalize();
    }

    public DemoScenarioResult run(DemoScenario scenario) {

        Objects.requireNonNull(scenario);

        Instant startedAt = Instant.now();
        long startedNanos = System.nanoTime();

        Map<String, String> measurements =
                new LinkedHashMap<>();

        try {

            PhoenixFramework framework =
                    PhoenixFramework.fromConfiguration(
                            configurationPath
                    );

            try (
                    DemoOrchestrator orchestrator =
                            new DemoOrchestrator(
                                    framework,
                                    DemoTopology.standard(),
                                    DemoProcessFactory.fromCurrentJvm()
                            );

                    ResilientDemoClient client =
                            new ResilientDemoClient(
                                    framework,
                                    Duration.ofMillis(1000)
                            );

                    HttpClient controlClient =
                            HttpClient.newBuilder()
                                    .connectTimeout(
                                            Duration.ofSeconds(2)
                                    )
                                    .build()
            ) {

                orchestrator.start();

                switch (scenario) {

                    case BASELINE ->
                            runBaseline(
                                    orchestrator,
                                    client,
                                    measurements
                            );

                    case CRASH_RECOVERY ->
                            runCrashRecovery(
                                    orchestrator,
                                    controlClient,
                                    measurements
                            );

                    case NETWORK_REROUTING ->
                            runNetworkRerouting(
                                    orchestrator,
                                    client,
                                    controlClient,
                                    measurements
                            );

                    case TIMEOUT_ISOLATION ->
                            runTimeoutIsolation(
                                    orchestrator,
                                    controlClient,
                                    measurements
                            );

                    case RETRY ->
                            runRetry(
                                    orchestrator,
                                    client,
                                    controlClient,
                                    measurements
                            );

                    case CIRCUIT_BREAKER ->
                            runCircuitBreaker(
                                    orchestrator,
                                    client,
                                    controlClient,
                                    measurements
                            );
                }

                measurements.put(
                        "monitoringCycles",
                        String.valueOf(
                                framework.getCompletedMonitoringCycles()
                        )
                );

                measurements.put(
                        "eventCount",
                        String.valueOf(
                                framework.getEventTimeline().size()
                        )
                );
            }

            return new DemoScenarioResult(
                    scenario,
                    true,
                    startedAt,
                    elapsed(startedNanos),
                    "Scenario completed successfully",
                    measurements
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            return new DemoScenarioResult(
                    scenario,
                    false,
                    startedAt,
                    elapsed(startedNanos),
                    "Scenario interrupted",
                    measurements
            );

        } catch (Exception exception) {

            return new DemoScenarioResult(
                    scenario,
                    false,
                    startedAt,
                    elapsed(startedNanos),
                    exception.getClass().getSimpleName()
                            + ": "
                            + exception.getMessage(),
                    measurements
            );
        }
    }

    private void runBaseline(
            DemoOrchestrator orchestrator,
            ResilientDemoClient client,
            Map<String, String> measurements)
            throws Exception {

        int successfulRequests = 0;

        for (DemoServiceDefinition service :
                orchestrator.getTopology().services()) {

            DemoHttpResponse response =
                    client.execute(service.serviceId());

            require(
                    response.isSuccessful(),
                    "Baseline request failed"
            );

            successfulRequests++;
        }

        measurements.put(
                "registeredServices",
                String.valueOf(
                        orchestrator.getServices().size()
                )
        );

        measurements.put(
                "successfulRequests",
                String.valueOf(successfulRequests)
        );

        measurements.put(
                "availabilityPercent",
                "100.0"
        );
    }

    private void runCrashRecovery(
            DemoOrchestrator orchestrator,
            HttpClient controlClient,
            Map<String, String> measurements)
            throws Exception {

        PhoenixFramework framework =
                orchestrator.getFramework();

        DemoServiceDefinition service =
                findService(orchestrator, "payment-1");

        long originalPid =
                readProcessId(controlClient, service);

        ProcessHandle originalProcess =
                ProcessHandle.current()
                        .children()
                        .filter(process ->
                                process.pid() == originalPid)
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Managed child process not found"
                                )
                        );

        long recoveryStarted = System.nanoTime();

        require(
                originalProcess.destroyForcibly(),
                "Unable to terminate managed process"
        );

        awaitCondition(
                () -> !originalProcess.isAlive(),
                Duration.ofSeconds(10)
        );

        awaitCondition(
                () -> framework
                        .getRecoveryStatistics("payment-1")
                        .successfulAttempts() >= 1,
                Duration.ofSeconds(20)
        );

        long replacementPid =
                readProcessId(controlClient, service);

        require(
                originalPid != replacementPid,
                "Replacement process was not created"
        );

        require(
                ProcessHandle.current()
                        .children()
                        .anyMatch(process ->
                                process.pid() == replacementPid
                                        && process.isAlive()),
                "Replacement is not a running child process"
        );

        require(
                framework.getServiceStatus("payment-1")
                        .orElseThrow() == ServiceStatus.HEALTHY,
                "Recovered service is not healthy"
        );

        require(
                get(controlClient, service.applicationUri())
                        .statusCode() == 200,
                "Application availability was not restored"
        );

        measurements.put(
                "originalPid",
                String.valueOf(originalPid)
        );

        measurements.put(
                "replacementPid",
                String.valueOf(replacementPid)
        );

        measurements.put(
                "observedRecoveryMillis",
                String.valueOf(
                        elapsed(recoveryStarted).toMillis()
                )
        );

        measurements.put(
                "successfulRecoveryAttempts",
                String.valueOf(
                        framework.getRecoveryStatistics("payment-1")
                                .successfulAttempts()
                )
        );
    }

    private void runNetworkRerouting(
            DemoOrchestrator orchestrator,
            ResilientDemoClient client,
            HttpClient controlClient,
            Map<String, String> measurements)
            throws Exception {

        PhoenixFramework framework =
                orchestrator.getFramework();

        DemoServiceDefinition primary =
                findService(orchestrator, "payment-1");

        long started = System.nanoTime();

        configureFailure(
                controlClient,
                primary,
                "mode=UNAVAILABLE"
        );

        awaitCondition(
                () -> framework.resolveAlternative("payment-1")
                        .isPresent(),
                Duration.ofSeconds(15)
        );

        DemoHttpResponse response =
                client.execute("payment-1");

        require(
                response.isSuccessful(),
                "Rerouted request failed"
        );

        require(
                response.isRerouted(),
                "Request was not rerouted"
        );

        require(
                "payment-2".equals(
                        response.respondingServiceId()
                ),
                "Unexpected alternative service"
        );

        measurements.put(
                "requestedService",
                response.requestedServiceId()
        );

        measurements.put(
                "respondingService",
                response.respondingServiceId()
        );

        measurements.put(
                "httpStatus",
                String.valueOf(response.statusCode())
        );

        measurements.put(
                "observedReroutingMillis",
                String.valueOf(
                        elapsed(started).toMillis()
                )
        );
    }

    private void runTimeoutIsolation(
            DemoOrchestrator orchestrator,
            HttpClient controlClient,
            Map<String, String> measurements)
            throws Exception {

        PhoenixFramework framework =
                orchestrator.getFramework();

        DemoServiceDefinition service =
                findService(orchestrator, "inventory-1");

        framework.recordHeartbeat("inventory-1");

        long heartbeatTimeoutMillis =
                framework.getConfiguration()
                        .monitoring()
                        .heartbeatTimeout()
                        .toMillis();

        Thread.sleep(heartbeatTimeoutMillis + 200);

        long started = System.nanoTime();

        configureFailure(
                controlClient,
                service,
                "mode=LATENCY&delayMillis=2000"
        );

        awaitCondition(
                () -> framework
                        .getServiceStatus("inventory-1")
                        .orElseThrow()
                        == ServiceStatus.ISOLATED,
                Duration.ofSeconds(15)
        );

        measurements.put(
                "serviceId",
                "inventory-1"
        );

        measurements.put(
                "heartbeatTimeoutMillis",
                String.valueOf(heartbeatTimeoutMillis)
        );

        measurements.put(
                "finalStatus",
                "ISOLATED"
        );

        measurements.put(
                "observedIsolationMillis",
                String.valueOf(
                        elapsed(started).toMillis()
                )
        );

        measurements.put(
                "processStillRunning",
                String.valueOf(
                        framework.getServiceInformation(
                                "inventory-1"
                        ).orElseThrow().processRunning()
                )
        );
    }

    private void runRetry(
            DemoOrchestrator orchestrator,
            ResilientDemoClient client,
            HttpClient controlClient,
            Map<String, String> measurements)
            throws Exception {

        PhoenixFramework framework =
                orchestrator.getFramework();

        DemoServiceDefinition service =
                findService(orchestrator, "payment-1");

        configureFailure(
                controlClient,
                service,
                "mode=APPLICATION_ERROR"
        );

        long started = System.nanoTime();

        try (var executor =
                     java.util.concurrent.Executors
                             .newSingleThreadExecutor()) {

            var restoration = executor.submit(() -> {

                awaitCondition(
                        () -> !framework.getEventTimeline()
                                .getEventsByType(
                                        PhoenixEventType.RETRY_SCHEDULED
                                )
                                .isEmpty(),
                        Duration.ofSeconds(5)
                );

                configureFailure(
                        controlClient,
                        service,
                        "mode=NORMAL"
                );

                return null;
            });

            DemoHttpResponse response =
                    client.execute("payment-1");

            restoration.get();

            require(
                    response.isSuccessful(),
                    "Request did not recover through retry"
            );

            long retryEvents =
                    framework.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.RETRY_SCHEDULED
                            )
                            .size();

            require(
                    retryEvents > 0,
                    "No retry events were recorded"
            );

            measurements.put(
                    "retryEvents",
                    String.valueOf(retryEvents)
            );

            measurements.put(
                    "finalHttpStatus",
                    String.valueOf(response.statusCode())
            );

            measurements.put(
                    "requestDurationMillis",
                    String.valueOf(
                            elapsed(started).toMillis()
                    )
            );
        }
    }

    private void runCircuitBreaker(
            DemoOrchestrator orchestrator,
            ResilientDemoClient client,
            HttpClient controlClient,
            Map<String, String> measurements)
            throws Exception {

        PhoenixFramework framework =
                orchestrator.getFramework();

        DemoServiceDefinition service =
                findService(orchestrator, "payment-1");

        configureFailure(
                controlClient,
                service,
                "mode=APPLICATION_ERROR"
        );

        boolean applicationFailureObserved = false;

        try {

            client.execute("payment-1");

        } catch (DemoHttpException exception) {

            applicationFailureObserved = true;
        }

        require(
                applicationFailureObserved,
                "Expected application failure was not observed"
        );

        require(
                framework.getCircuitBreakerState("payment-1")
                        .orElseThrow()
                        == CircuitBreakerState.OPEN,
                "Circuit breaker did not open"
        );

        measurements.put(
                "stateAfterFailures",
                "OPEN"
        );

        boolean rejected = false;

        try {

            client.execute("payment-1");

        } catch (CircuitBreakerOpenException exception) {

            rejected = true;
        }

        require(
                rejected,
                "Open circuit did not reject request"
        );

        measurements.put(
                "requestRejected",
                "true"
        );

        configureFailure(
                controlClient,
                service,
                "mode=NORMAL"
        );

        long cooldownMillis =
                framework.getConfiguration()
                        .circuitBreaker()
                        .openDuration()
                        .toMillis();

        Thread.sleep(cooldownMillis + 200);

        DemoHttpResponse response =
                client.execute("payment-1");

        require(
                response.isSuccessful(),
                "Circuit breaker recovery request failed"
        );

        require(
                framework.getCircuitBreakerState("payment-1")
                        .orElseThrow()
                        == CircuitBreakerState.CLOSED,
                "Circuit breaker did not close"
        );

        measurements.put(
                "finalState",
                "CLOSED"
        );

        measurements.put(
                "cooldownMillis",
                String.valueOf(cooldownMillis)
        );

        measurements.put(
                "finalHttpStatus",
                String.valueOf(response.statusCode())
        );
    }

    private DemoServiceDefinition findService(
            DemoOrchestrator orchestrator,
            String serviceId) {

        return orchestrator.getTopology()
                .findById(serviceId)
                .orElseThrow();
    }

    private void configureFailure(
            HttpClient client,
            DemoServiceDefinition service,
            String parameters)
            throws Exception {

        URI uri = URI.create(
                service.failureControlUri()
                        + "?"
                        + parameters
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(2))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<String> response =
                client.send(
                        request,
                        HttpResponse.BodyHandlers.ofString()
                );

        require(
                response.statusCode() == 200,
                "Unable to configure failure: "
                        + service.serviceId()
        );
    }

    private HttpResponse<String> get(
            HttpClient client,
            URI uri)
            throws Exception {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofSeconds(2))
                .GET()
                .build();

        return client.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private long readProcessId(
            HttpClient client,
            DemoServiceDefinition service)
            throws Exception {

        HttpResponse<String> response =
                get(client, service.informationUri());

        require(
                response.statusCode() == 200,
                "Unable to retrieve process information"
        );

        var matcher = Pattern.compile(
                "\"processId\"\\s*:\\s*(\\d+)"
        ).matcher(response.body());

        require(
                matcher.find(),
                "Process ID missing from response"
        );

        return Long.parseLong(matcher.group(1));
    }

    private void awaitCondition(
            BooleanSupplier condition,
            Duration timeout)
            throws InterruptedException {

        long deadline =
                System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            if (condition.getAsBoolean()) {
                return;
            }

            Thread.sleep(20);
        }

        require(
                condition.getAsBoolean(),
                "Condition was not satisfied before timeout"
        );
    }

    private void require(
            boolean condition,
            String message) {

        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private Duration elapsed(long startedNanos) {

        return Duration.ofNanos(
                System.nanoTime() - startedNanos
        );
    }
}
