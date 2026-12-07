
package com.phoenix.core;

import com.sun.net.httpserver.HttpServer;

import com.phoenix.core.config.ConfigurationLoader;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.registry.ServiceInformation;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerOpenException;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class PhoenixEndToEndIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    private Properties configurationProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.intervalMillis", "100"
        );

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis", "2000"
        );

        properties.setProperty(
                "monitoring.healthCheckTimeoutMillis", "500"
        );

        properties.setProperty(
                "recovery.verification.maxAttempts", "30"
        );

        properties.setProperty(
                "recovery.verification.retryDelayMillis", "100"
        );

        properties.setProperty(
                "recovery.verification.timeoutMillis", "15000"
        );

        properties.setProperty(
                "recovery.cooldownMillis", "1000"
        );

        properties.setProperty(
                "retry.maxAttempts", "3"
        );

        properties.setProperty(
                "retry.initialDelayMillis", "10"
        );

        properties.setProperty(
                "retry.maxDelayMillis", "40"
        );

        properties.setProperty(
                "circuitBreaker.failureThreshold", "3"
        );

        properties.setProperty(
                "circuitBreaker.openDurationMillis", "30000"
        );

        return properties;
    }

    private PhoenixFramework createFramework() {

        return new PhoenixFramework(
                new ConfigurationLoader().load(
                        configurationProperties()
                )
        );
    }

    private void awaitCondition(
            BooleanSupplier condition,
            Duration timeout)
            throws InterruptedException {

        long start = System.nanoTime();

        while (!condition.getAsBoolean()) {

            if (System.nanoTime() - start
                    >= timeout.toNanos()) {

                fail("Condition did not become true within "
                        + timeout);
            }

            Thread.sleep(25);
        }
    }

    private int availablePort() throws IOException {

        try (ServerSocket socket = new ServerSocket(0)) {

            return socket.getLocalPort();
        }
    }

    private ProcessConfiguration processConfiguration(
            int port,
            String serviceId,
            Path pidFile) {

        String executable =
                System.getProperty("os.name")
                        .toLowerCase(Locale.ROOT)
                        .contains("windows")
                        ? "java.exe"
                        : "java";

        String java = Path.of(
                System.getProperty("java.home"),
                "bin",
                executable
        ).toString();

        return new ProcessConfiguration(
                List.of(
                        java,
                        "-cp",
                        System.getProperty("java.class.path"),
                        IntegrationTestService.class.getName(),
                        Integer.toString(port),
                        serviceId,
                        pidFile.toAbsolutePath().toString()
                ),
                Path.of(".")
        );
    }

    private long readPid(Path pidFile) {

        try {

            return Long.parseLong(
                    Files.readString(pidFile).trim()
            );

        } catch (IOException | NumberFormatException exception) {

            return -1;
        }
    }

    private boolean isProcessAlive(long pid) {

        if (pid <= 0) {

            return false;
        }

        return ProcessHandle.of(pid)
                .map(ProcessHandle::isAlive)
                .orElse(false);
    }

    private void terminateProcess(long pid)
            throws Exception {

        ProcessHandle process =
                ProcessHandle.of(pid).orElseThrow();

        assertTrue(process.destroyForcibly());

        process.onExit().get(
                5,
                TimeUnit.SECONDS
        );
    }

    private boolean isHealthy(
            PhoenixFramework phoenix,
            String serviceId) {

        return phoenix.getServiceStatus(serviceId)
                .orElse(ServiceStatus.UNKNOWN)
                == ServiceStatus.HEALTHY;
    }

    private boolean hasEvent(
            PhoenixFramework phoenix,
            String serviceId,
            PhoenixEventType type) {

        return phoenix.getEventTimeline()
                .getServiceTimeline(serviceId)
                .stream()
                .anyMatch(event -> event.type() == type);
    }

    private String requestService(
            String host,
            int port)
            throws Exception {

        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build()) {

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(
                            "http://" + host + ":" + port
                                    + "/service"
                    ))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();

            HttpResponse<String> response =
                    client.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            if (response.statusCode() != 200) {

                throw new IOException(
                        "Unexpected HTTP status: "
                                + response.statusCode()
                );
            }

            return response.body();
        }
    }

    @Test
    void shouldMonitorHealthyExternalService()
            throws Exception {

        try (LocalHttpService service =
                     new LocalHttpService("payment-1");

             PhoenixFramework phoenix =
                     createFramework()) {

            assertTrue(
                    phoenix.registerService(
                            "payment-1",
                            "payment",
                            "127.0.0.1",
                            service.port()
                    )
            );

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1"),
                    Duration.ofSeconds(10)
            );

            assertEquals(
                    "payment-1",
                    requestService(
                            "127.0.0.1",
                            service.port()
                    )
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.HEALTH_CHECK_SUCCEEDED
                    )
            );

            assertEquals(
                    0,
                    phoenix.getRecoveryStatistics(
                            "payment-1"
                    ).totalAttempts()
            );
        }
    }

    @Test
    void shouldAutomaticallyRestartCrashedManagedProcess()
            throws Exception {

        int port = availablePort();

        Path pidFile =
                temporaryDirectory.resolve("payment.pid");

        try (PhoenixFramework phoenix =
                     createFramework()) {

            assertTrue(
                    phoenix.registerManagedService(
                            "payment-1",
                            "payment",
                            "127.0.0.1",
                            port,
                            processConfiguration(
                                    port,
                                    "payment-1",
                                    pidFile
                            )
                    )
            );

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            awaitCondition(
                    () -> isProcessAlive(readPid(pidFile)),
                    Duration.ofSeconds(10)
            );

            long originalPid = readPid(pidFile);

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1"),
                    Duration.ofSeconds(10)
            );

            assertEquals(
                    "payment-1",
                    requestService("127.0.0.1", port)
            );

            terminateProcess(originalPid);

            awaitCondition(
                    () -> {

                        long replacementPid =
                                readPid(pidFile);

                        return replacementPid > 0
                                && replacementPid != originalPid
                                && isProcessAlive(replacementPid)
                                && isHealthy(
                                phoenix,
                                "payment-1"
                        )
                                && phoenix.getRecoveryStatistics(
                                "payment-1"
                        ).successfulAttempts() >= 1;
                    },
                    Duration.ofSeconds(20)
            );

            long replacementPid = readPid(pidFile);

            assertNotEquals(
                    originalPid,
                    replacementPid
            );

            assertFalse(
                    isProcessAlive(originalPid)
            );

            assertTrue(
                    isProcessAlive(replacementPid)
            );

            assertEquals(
                    "payment-1",
                    requestService("127.0.0.1", port)
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.FAILURE_DETECTED
                    )
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.FAILURE_CLASSIFIED
                    )
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.SERVICE_RESTARTED
                    )
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.RECOVERY_SUCCEEDED
                    )
            );

            phoenix.close();

            assertFalse(
                    isProcessAlive(replacementPid)
            );
        }
    }

    @Test
    void shouldAutomaticallyRerouteToHealthyAlternative()
            throws Exception {

        try (LocalHttpService primary =
                     new LocalHttpService("payment-1");

             LocalHttpService backup =
                     new LocalHttpService("payment-2");

             PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    primary.port()
            );

            phoenix.registerService(
                    "payment-2",
                    "payment",
                    "127.0.0.1",
                    backup.port()
            );

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1")
                            && isHealthy(phoenix, "payment-2"),
                    Duration.ofSeconds(10)
            );

            primary.close();

            awaitCondition(
                    () -> phoenix.resolveAlternative(
                            "payment-1"
                    ).isPresent(),
                    Duration.ofSeconds(10)
            );

            ServiceInformation alternative =
                    phoenix.resolveAlternative("payment-1")
                            .orElseThrow();

            assertEquals(
                    "payment-2",
                    alternative.serviceId()
            );

            assertEquals(
                    "payment-2",
                    requestService(
                            alternative.host(),
                            alternative.port()
                    )
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.SERVICE_REROUTED
                    )
            );
        }
    }

    @Test
    void shouldIsolateServiceAfterHeartbeatTimeout()
            throws Exception {

        Properties properties =
                configurationProperties();

        properties.setProperty(
                "monitoring.heartbeatTimeoutMillis",
                "300"
        );

        try (LocalHttpService service =
                     new LocalHttpService("payment-1");

             PhoenixFramework phoenix =
                     new PhoenixFramework(
                             new ConfigurationLoader()
                                     .load(properties)
                     )) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    service.port()
            );

            phoenix.recordHeartbeat("payment-1");

            Thread.sleep(400);

            service.close();

            phoenix.start();

            awaitCondition(
                    () -> phoenix.getServiceStatus(
                            "payment-1"
                    ).orElseThrow()
                            == ServiceStatus.ISOLATED,
                    Duration.ofSeconds(10)
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.SERVICE_ISOLATED
                    )
            );

            assertThrows(
                    IllegalStateException.class,
                    () -> phoenix.executeResilient(
                            "payment-1",
                            () -> "Should not execute",
                            exception -> false,
                            exception -> true
                    )
            );
        }
    }

    @Test
    void shouldRecoverTemporaryApplicationFailure()
            throws Exception {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    8081
            );

            AtomicInteger attempts =
                    new AtomicInteger();

            String response = phoenix.executeResilient(
                    "payment-1",
                    () -> {

                        if (attempts.incrementAndGet() < 3) {

                            throw new IOException(
                                    "Temporary application failure"
                            );
                        }

                        return "SUCCESS";
                    },
                    exception ->
                            exception instanceof IOException,
                    exception ->
                            exception instanceof IOException
            );

            assertEquals("SUCCESS", response);

            assertEquals(3, attempts.get());

            assertEquals(
                    CircuitBreakerState.CLOSED,
                    phoenix.getCircuitBreakerState(
                            "payment-1"
                    ).orElseThrow()
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.RETRY_SUCCEEDED
                    )
            );
        }
    }

    @Test
    void shouldPreventRepeatedFailingApplicationRequests() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    8081
            );

            AtomicInteger attempts =
                    new AtomicInteger();

            for (int i = 0; i < 3; i++) {

                assertThrows(
                        IOException.class,
                        () -> phoenix.executeResilient(
                                "payment-1",
                                () -> {

                                    attempts.incrementAndGet();

                                    throw new IOException(
                                            "Persistent failure"
                                    );
                                },
                                exception -> false,
                                exception -> true
                        )
                );
            }

            assertEquals(
                    CircuitBreakerState.OPEN,
                    phoenix.getCircuitBreakerState(
                            "payment-1"
                    ).orElseThrow()
            );

            assertThrows(
                    CircuitBreakerOpenException.class,
                    () -> phoenix.executeResilient(
                            "payment-1",
                            attempts::incrementAndGet,
                            exception -> true,
                            exception -> true
                    )
            );

            assertEquals(3, attempts.get());
        }
    }

    @Test
    void shouldNotRestartIntentionallyStoppedProcess()
            throws Exception {

        int port = availablePort();

        Path pidFile =
                temporaryDirectory.resolve("intentional.pid");

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerManagedService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    port,
                    processConfiguration(
                            port,
                            "payment-1",
                            pidFile
                    )
            );

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            awaitCondition(
                    () -> isProcessAlive(readPid(pidFile)),
                    Duration.ofSeconds(10)
            );

            long originalPid = readPid(pidFile);

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1"),
                    Duration.ofSeconds(10)
            );

            assertTrue(
                    phoenix.stopManagedService("payment-1")
            );

            long completedCycles =
                    phoenix.getCompletedMonitoringCycles();

            awaitCondition(
                    () -> phoenix.getCompletedMonitoringCycles()
                            >= completedCycles + 5,
                    Duration.ofSeconds(10)
            );

            assertFalse(
                    isProcessAlive(originalPid)
            );

            assertEquals(
                    originalPid,
                    readPid(pidFile)
            );

            assertEquals(
                    ServiceStatus.ISOLATED,
                    phoenix.getServiceStatus(
                            "payment-1"
                    ).orElseThrow()
            );

            assertEquals(
                    0,
                    phoenix.getRecoveryStatistics(
                            "payment-1"
                    ).totalAttempts()
            );
        }
    }

    @Test
    void shouldLoadExternalServiceSpecificRecoveryPolicy()
            throws Exception {

        Properties properties =
                configurationProperties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.NETWORK",
                "ISOLATE"
        );

        Path configurationFile =
                temporaryDirectory.resolve(
                        "phoenix.properties"
                );

        try (var writer =
                     Files.newBufferedWriter(
                             configurationFile
                     )) {

            properties.store(
                    writer,
                    "Phoenix integration configuration"
            );
        }

        try (LocalHttpService primary =
                     new LocalHttpService("payment-1");

             LocalHttpService backup =
                     new LocalHttpService("payment-2");

             PhoenixFramework phoenix =
                     PhoenixFramework.fromConfiguration(
                             configurationFile
                     )) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    primary.port()
            );

            phoenix.registerService(
                    "payment-2",
                    "payment",
                    "127.0.0.1",
                    backup.port()
            );

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1")
                            && isHealthy(phoenix, "payment-2"),
                    Duration.ofSeconds(10)
            );

            primary.close();

            awaitCondition(
                    () -> phoenix.getServiceStatus(
                            "payment-1"
                    ).orElseThrow()
                            == ServiceStatus.ISOLATED,
                    Duration.ofSeconds(10)
            );

            assertTrue(
                    phoenix.resolveAlternative(
                            "payment-1"
                    ).isEmpty()
            );

            assertTrue(
                    hasEvent(
                            phoenix,
                            "payment-1",
                            PhoenixEventType.SERVICE_ISOLATED
                    )
            );
        }
    }

    @Test
    void shouldMaintainCompleteRecoveryEventSequence()
            throws Exception {

        try (LocalHttpService primary =
                     new LocalHttpService("payment-1");

             LocalHttpService backup =
                     new LocalHttpService("payment-2");

             PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    primary.port()
            );

            phoenix.registerService(
                    "payment-2",
                    "payment",
                    "127.0.0.1",
                    backup.port()
            );

            phoenix.start();

            awaitCondition(
                    () -> isHealthy(phoenix, "payment-1")
                            && isHealthy(phoenix, "payment-2"),
                    Duration.ofSeconds(10)
            );

            primary.close();

            awaitCondition(
                    () -> phoenix.getRecoveryStatistics(
                            "payment-1"
                    ).successfulAttempts() >= 1,
                    Duration.ofSeconds(10)
            );

            List<PhoenixEventType> events =
                    phoenix.getEventTimeline()
                            .getServiceTimeline("payment-1")
                            .stream()
                            .map(PhoenixEvent::type)
                            .toList();

            int detected = events.indexOf(
                    PhoenixEventType.FAILURE_DETECTED
            );

            int classified = events.indexOf(
                    PhoenixEventType.FAILURE_CLASSIFIED
            );

            int started = events.indexOf(
                    PhoenixEventType.RECOVERY_STARTED
            );

            int rerouted = events.indexOf(
                    PhoenixEventType.SERVICE_REROUTED
            );

            int succeeded = events.indexOf(
                    PhoenixEventType.RECOVERY_SUCCEEDED
            );

            assertTrue(detected >= 0);
            assertTrue(classified > detected);
            assertTrue(started > classified);
            assertTrue(rerouted > started);
            assertTrue(succeeded > rerouted);
        }
    }

    @Test
    void shouldExposeFinalDiagnosticsAfterShutdown()
            throws Exception {

        try (LocalHttpService service =
                     new LocalHttpService("payment-1");

             PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment",
                    "127.0.0.1",
                    service.port()
            );

            phoenix.start();

            awaitCondition(
                    () -> phoenix.getCompletedMonitoringCycles()
                            >= 3,
                    Duration.ofSeconds(10)
            );

            phoenix.close();

            assertTrue(phoenix.isClosed());

            assertTrue(
                    phoenix.isShutdownCompleted()
            );

            assertFalse(
                    phoenix.getMonitoringStatistics().running()
            );

            assertTrue(
                    phoenix.getMonitoringStatistics()
                            .completedCycles() >= 3
            );

            assertTrue(
                    phoenix.getMonitoringStatistics()
                            .processedServices() >= 3
            );

            assertEquals(
                    1,
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.FRAMEWORK_STOPPED
                            )
                            .size()
            );
        }
    }

    private static final class LocalHttpService
            implements AutoCloseable {

        private final HttpServer server;

        private final int port;

        private boolean closed;

        private LocalHttpService(String serviceId)
                throws IOException {

            server = HttpServer.create(
                    new InetSocketAddress(
                            "127.0.0.1",
                            0
                    ),
                    0
            );

            port = server.getAddress().getPort();

            server.createContext(
                    "/health",
                    exchange -> {

                        byte[] response =
                                "UP".getBytes(
                                        StandardCharsets.UTF_8
                                );

                        try {

                            exchange.sendResponseHeaders(
                                    200,
                                    response.length
                            );

                            exchange.getResponseBody()
                                    .write(response);

                        } finally {

                            exchange.close();
                        }
                    }
            );

            server.createContext(
                    "/service",
                    exchange -> {

                        byte[] response =
                                serviceId.getBytes(
                                        StandardCharsets.UTF_8
                                );

                        try {

                            exchange.sendResponseHeaders(
                                    200,
                                    response.length
                            );

                            exchange.getResponseBody()
                                    .write(response);

                        } finally {

                            exchange.close();
                        }
                    }
            );

            server.start();
        }

        private int port() {

            return port;
        }

        @Override
        public synchronized void close() {

            if (closed) {

                return;
            }

            closed = true;

            server.stop(0);
        }
    }
}
