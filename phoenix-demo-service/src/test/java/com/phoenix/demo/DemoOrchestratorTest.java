
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.event.PhoenixEventType;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class DemoOrchestratorTest {

    @TempDir
    Path temporaryDirectory;

    private PhoenixFramework framework;
    private DemoTopology topology;
    private DemoOrchestrator orchestrator;
    private HttpClient client;

    @BeforeEach
    void setUp() throws Exception {

        Path configurationFile =
                temporaryDirectory.resolve("phoenix.properties");

        Files.writeString(configurationFile, """
                monitoring.heartbeatTimeoutMillis=2000
                monitoring.intervalMillis=100
                monitoring.healthCheckTimeoutMillis=500
                recovery.verification.maxAttempts=30
                recovery.verification.retryDelayMillis=100
                recovery.verification.timeoutMillis=15000
                recovery.cooldownMillis=1000
                """);

        framework = PhoenixFramework.fromConfiguration(
                configurationFile
        );

        try (
                ServerSocket first = new ServerSocket(
                        0, 0, InetAddress.getLoopbackAddress()
                );
                ServerSocket second = new ServerSocket(
                        0, 0, InetAddress.getLoopbackAddress()
                )
        ) {

            topology = new DemoTopology(List.of(
                    new DemoServiceDefinition(
                            "payment-1",
                            "payment",
                            first.getLocalPort()
                    ),
                    new DemoServiceDefinition(
                            "payment-2",
                            "payment",
                            second.getLocalPort()
                    )
            ));
        }

        orchestrator = new DemoOrchestrator(
                framework,
                topology,
                DemoProcessFactory.fromCurrentJvm()
        );

        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @AfterEach
    void tearDown() {

        try {

            if (orchestrator != null) {
                orchestrator.close();
            }

        } finally {

            if (client != null) {
                client.close();
            }
        }
    }

    @Test
    void shouldStartOrchestrationSuccessfully()
            throws Exception {

        assertTrue(orchestrator.start());
        assertTrue(orchestrator.isRunning());
        assertTrue(framework.isRunning());
    }

    @Test
    void shouldRegisterAllTopologyServices()
            throws Exception {

        orchestrator.start();

        assertEquals(
                topology.size(),
                framework.getRegisteredServiceCount()
        );
    }

    @Test
    void shouldLaunchManagedProcesses()
            throws Exception {

        orchestrator.start();

        assertTrue(
                orchestrator.getServices()
                        .stream()
                        .allMatch(service ->
                                service.managed()
                                        && service.processRunning())
        );
    }

    @Test
    void shouldVerifyAllServicesAsHealthy()
            throws Exception {

        orchestrator.start();

        assertTrue(
                orchestrator.getServices()
                        .stream()
                        .allMatch(service ->
                                service.status()
                                        == ServiceStatus.HEALTHY)
        );
    }

    @Test
    void shouldLaunchIndependentJvmProcesses()
            throws Exception {

        orchestrator.start();

        Set<Long> processIds = new HashSet<>();

        for (DemoServiceDefinition service :
                topology.services()) {

            processIds.add(readProcessId(service));
        }

        assertEquals(topology.size(), processIds.size());

        assertFalse(
                processIds.contains(
                        ProcessHandle.current().pid()
                )
        );

        for (long processId : processIds) {

            assertTrue(
                    ProcessHandle.current()
                            .children()
                            .anyMatch(process ->
                                    process.pid() == processId)
            );
        }
    }

    @Test
    void shouldExposeHealthyHttpEndpoints()
            throws Exception {

        orchestrator.start();

        for (DemoServiceDefinition service :
                topology.services()) {

            HttpResponse<String> response =
                    get(service.healthUri());

            assertEquals(200, response.statusCode());
            assertEquals("UP", response.body());
        }
    }

    @Test
    void shouldRejectDuplicateStart()
            throws Exception {

        assertTrue(orchestrator.start());
        assertFalse(orchestrator.start());
    }

    @Test
    void shouldExposeFrameworkAndTopology() {

        assertSame(
                framework,
                orchestrator.getFramework()
        );

        assertSame(
                topology,
                orchestrator.getTopology()
        );
    }

    @Test
    void shouldRecoverTerminatedProcess()
            throws Exception {

        orchestrator.start();

        DemoServiceDefinition primary =
                topology.findById("payment-1")
                        .orElseThrow();

        DemoServiceDefinition secondary =
                topology.findById("payment-2")
                        .orElseThrow();

        long originalPid = readProcessId(primary);
        long secondaryPid = readProcessId(secondary);

        ProcessHandle originalProcess =
                ProcessHandle.current()
                        .children()
                        .filter(process ->
                                process.pid() == originalPid)
                        .findFirst()
                        .orElseThrow();

        assertTrue(originalProcess.destroyForcibly());

        awaitCondition(() -> !originalProcess.isAlive());

        awaitCondition(() ->
                framework.getRecoveryStatistics("payment-1")
                        .successfulAttempts() >= 1
        );

        long replacementPid = readProcessId(primary);

        assertNotEquals(originalPid, replacementPid);

        assertTrue(
                ProcessHandle.current()
                        .children()
                        .anyMatch(process ->
                                process.pid() == replacementPid
                                        && process.isAlive())
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                framework.getServiceStatus("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                200,
                get(primary.applicationUri()).statusCode()
        );

        assertEquals(
                secondaryPid,
                readProcessId(secondary)
        );

        assertFalse(
                framework.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.SERVICE_RESTARTED
                        )
                        .isEmpty()
        );
    }

    @Test
    void shouldTerminateManagedProcessesOnClose()
            throws Exception {

        orchestrator.start();

        Set<Long> processIds = new HashSet<>();

        for (DemoServiceDefinition service :
                topology.services()) {

            processIds.add(readProcessId(service));
        }

        orchestrator.close();

        assertTrue(orchestrator.isClosed());
        assertFalse(orchestrator.isRunning());
        assertFalse(framework.isRunning());

        for (long processId : processIds) {

            awaitCondition(() ->
                    ProcessHandle.of(processId)
                            .map(process -> !process.isAlive())
                            .orElse(true)
            );
        }
    }

    @Test
    void shouldReleaseServicePortsOnClose()
            throws Exception {

        orchestrator.start();
        orchestrator.close();

        for (DemoServiceDefinition service :
                topology.services()) {

            assertThrows(
                    java.io.IOException.class,
                    () -> get(service.healthUri())
            );
        }
    }

    @Test
    void shouldSupportRepeatedClose() {

        orchestrator.close();

        assertDoesNotThrow(orchestrator::close);
    }

    @Test
    void shouldRejectStartAfterClose() {

        orchestrator.close();

        assertThrows(
                IllegalStateException.class,
                orchestrator::start
        );
    }

    @Test
    void shouldRejectPreviouslyUsedFramework() {

        assertTrue(framework.registerService(
                "existing-service",
                "existing",
                "127.0.0.1",
                9999
        ));

        assertThrows(
                IllegalStateException.class,
                orchestrator::start
        );

        assertFalse(orchestrator.isRunning());
    }

    private HttpResponse<String> get(URI uri)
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
            DemoServiceDefinition service)
            throws Exception {

        HttpResponse<String> response =
                get(service.informationUri());

        assertEquals(200, response.statusCode());

        var matcher = Pattern.compile(
                "\"processId\"\\s*:\\s*(\\d+)"
        ).matcher(response.body());

        assertTrue(
                matcher.find(),
                "Process ID missing from response"
        );

        return Long.parseLong(matcher.group(1));
    }

    private void awaitCondition(BooleanSupplier condition)
            throws InterruptedException {

        long deadline = System.nanoTime()
                + Duration.ofSeconds(20).toNanos();

        while (System.nanoTime() < deadline) {

            if (condition.getAsBoolean()) {
                return;
            }

            Thread.sleep(50);
        }

        assertTrue(
                condition.getAsBoolean(),
                "Condition was not satisfied before timeout"
        );
    }
}
