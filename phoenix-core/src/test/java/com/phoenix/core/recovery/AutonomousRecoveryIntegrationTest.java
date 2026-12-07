
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;
import com.phoenix.core.event.*;
import com.phoenix.core.failure.AutomatedFailureDetector;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.MonitoringScheduler;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HttpHealthProbe;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class AutonomousRecoveryIntegrationTest {

    private InMemoryEventStore eventStore;
    private CentralizedEventPublisher publisher;
    private ServiceRegistry registry;
    private HeartbeatMonitor heartbeatMonitor;
    private RecoveryEngine engine;
    private RecoveryCoordinator coordinator;
    private InMemoryServiceRerouter rerouter;
    private MonitoringScheduler scheduler;

    private final List<TestHttpService> servers =
            new ArrayList<>();

    @BeforeEach
    void setUp() {

        eventStore = new InMemoryEventStore(10000);

        publisher =
                new CentralizedEventPublisher(eventStore);

        registry = new ServiceRegistry(publisher);

        heartbeatMonitor = new HeartbeatMonitor(
                registry,
                15000,
                publisher
        );

        ActiveHealthChecker healthChecker =
                new ActiveHealthChecker(
                        registry,
                        new HttpHealthProbe(
                                Duration.ofSeconds(2)
                        ),
                        publisher
                );

        AutomatedFailureDetector detector =
                new AutomatedFailureDetector(
                        registry,
                        heartbeatMonitor,
                        healthChecker,
                        publisher
                );

        rerouter = new InMemoryServiceRerouter(
                registry
        );

        engine = new RecoveryEngine(publisher);

        engine.registerStrategy(
                FailureType.NETWORK,
                new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        rerouter,
                        publisher
                )
        );

        engine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        coordinator = new RecoveryCoordinator(
                registry,
                engine,
                new RecoveryTracker(
                        RecoveryConfiguration.defaults()
                )
        );

        scheduler = new MonitoringScheduler(
                registry,
                detector,
                coordinator,
                Duration.ofMillis(100)
        );
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        scheduler.close();

        try {

            assertTrue(
                    scheduler.awaitTermination(
                            Duration.ofSeconds(5)
                    )
            );

        } finally {

            for (TestHttpService server : servers) {

                server.close();
            }
        }
    }

    private TestHttpService startService(
            String serviceId) throws IOException {

        TestHttpService service =
                new TestHttpService(serviceId);

        servers.add(service);

        return service;
    }

    private ServiceInstance register(
            TestHttpService server,
            String serviceName) {

        ServiceInstance instance =
                new ServiceInstance(
                        server.serviceId,
                        serviceName,
                        "127.0.0.1",
                        server.getPort()
                );

        registry.register(instance);

        heartbeatMonitor.recordHeartbeat(
                instance.getServiceId()
        );

        return instance;
    }

    private long countEvents(
            PhoenixEventType type,
            String serviceId) {

        return eventStore.snapshot()
                .stream()
                .filter(event ->
                        event.type() == type
                                && event.serviceId()
                                .equals(serviceId)
                )
                .count();
    }

    private void awaitCondition(
            BooleanSupplier condition)
            throws InterruptedException {

        long start = System.nanoTime();

        long timeout =
                Duration.ofSeconds(10).toNanos();

        while (!condition.getAsBoolean()) {

            if (System.nanoTime() - start >= timeout) {

                fail("Timed out waiting for recovery");
            }

            Thread.sleep(20);
        }
    }

    private String requestService(
            ServiceInstance service) throws Exception {

        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build()) {

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(
                            "http://"
                                    + service.getHost()
                                    + ":"
                                    + service.getPort()
                                    + "/service"
                    ))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();

            HttpResponse<String> response =
                    client.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            assertEquals(200, response.statusCode());

            return response.body();
        }
    }

    @Test
    void shouldMonitorRealHealthyHttpService()
            throws Exception {

        TestHttpService server =
                startService("payment-1");

        ServiceInstance service =
                register(server, "payment");

        assertTrue(scheduler.runCycle());

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(
                0,
                scheduler.getDetectedFailures()
        );

        assertEquals(
                "payment-1",
                requestService(service)
        );
    }

    @Test
    void shouldAutomaticallyRerouteAfterHttpServiceStops()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        ServiceInstance primary =
                register(primaryServer, "payment");

        ServiceInstance backup =
                register(backupServer, "payment");

        assertTrue(scheduler.runCycle());

        assertEquals(
                "payment-1",
                requestService(primary)
        );

        primaryServer.close();

        assertTrue(scheduler.runCycle());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                primary.getStatus()
        );

        assertSame(
                backup,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                "payment-2",
                requestService(backup)
        );

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .successfulAttempts()
        );
    }

    @Test
    void shouldDetectRealHttp503Response()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        ServiceInstance primary =
                register(primaryServer, "payment");

        register(backupServer, "payment");

        primaryServer.setHealthy(false);

        assertTrue(scheduler.runCycle());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                primary.getStatus()
        );

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isPresent()
        );

        assertEquals(
                1,
                countEvents(
                        PhoenixEventType.FAILURE_DETECTED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldRestoreHealthAfterServiceRecovers()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        ServiceInstance primary =
                register(primaryServer, "payment");

        register(backupServer, "payment");

        primaryServer.setHealthy(false);

        scheduler.runCycle();

        assertEquals(
                ServiceStatus.UNHEALTHY,
                primary.getStatus()
        );

        primaryServer.setHealthy(true);

        scheduler.runCycle();

        assertEquals(
                ServiceStatus.HEALTHY,
                primary.getStatus()
        );

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .totalAttempts()
        );
    }

    @Test
    void shouldPreventRepeatedRecoveryDuringRealOutage()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        register(primaryServer, "payment");

        register(backupServer, "payment");

        primaryServer.setHealthy(false);

        for (int i = 0; i < 5; i++) {

            assertTrue(scheduler.runCycle());
        }

        RecoveryStatistics statistics =
                coordinator.getStatistics("payment-1");

        assertEquals(
                1,
                statistics.totalAttempts()
        );

        assertEquals(
                4,
                statistics.cooldownRejections()
        );

        assertEquals(
                1,
                countEvents(
                        PhoenixEventType.SERVICE_REROUTED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldReportFailedRecoveryWithoutHealthyAlternative()
            throws Exception {

        TestHttpService server =
                startService("payment-1");

        register(server, "payment");

        server.setHealthy(false);

        scheduler.runCycle();

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .failedAttempts()
        );

        assertEquals(
                1,
                countEvents(
                        PhoenixEventType.RECOVERY_FAILED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldRecoverThroughBackgroundScheduler()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        ServiceInstance primary =
                register(primaryServer, "payment");

        ServiceInstance backup =
                register(backupServer, "payment");

        CountDownLatch recoveryCompleted =
                new CountDownLatch(1);

        publisher.subscribe(event -> {

            if (event.type()
                    == PhoenixEventType.RECOVERY_SUCCEEDED
                    && event.serviceId().equals("payment-1")) {

                recoveryCompleted.countDown();
            }
        });

        assertTrue(scheduler.start());

        awaitCondition(
                () -> scheduler.getCompletedCycles() >= 1
        );

        primaryServer.close();

        assertTrue(
                recoveryCompleted.await(
                        10,
                        TimeUnit.SECONDS
                )
        );

        awaitCondition(
                () -> coordinator
                        .getStatistics("payment-1")
                        .successfulAttempts() == 1
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                primary.getStatus()
        );

        assertSame(
                backup,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                "payment-2",
                requestService(backup)
        );
    }

    @Test
    void shouldRecordAutonomousRecoveryTimeline()
            throws Exception {

        TestHttpService primaryServer =
                startService("payment-1");

        TestHttpService backupServer =
                startService("payment-2");

        register(primaryServer, "payment");

        register(backupServer, "payment");

        primaryServer.setHealthy(false);

        scheduler.runCycle();

        List<PhoenixEventType> types =
                eventStore.snapshot()
                        .stream()
                        .filter(event ->
                                event.serviceId()
                                        .equals("payment-1")
                        )
                        .map(PhoenixEvent::type)
                        .toList();

        List<PhoenixEventType> expected =
                List.of(
                        PhoenixEventType.HEALTH_CHECK_FAILED,
                        PhoenixEventType.FAILURE_DETECTED,
                        PhoenixEventType.FAILURE_CLASSIFIED,
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_REROUTED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                );

        int position = -1;

        for (PhoenixEventType type : expected) {

            int next = types.indexOf(type);

            assertTrue(
                    next > position,
                    "Missing or incorrectly ordered event: "
                            + type
            );

            position = next;
        }
    }

    private static final class TestHttpService
            implements AutoCloseable {

        private final String serviceId;

        private final HttpServer server;

        private final AtomicBoolean healthy =
                new AtomicBoolean(true);

        private final AtomicBoolean closed =
                new AtomicBoolean(false);

        private TestHttpService(String serviceId)
                throws IOException {

            this.serviceId = serviceId;

            server = HttpServer.create(
                    new InetSocketAddress(
                            "127.0.0.1",
                            0
                    ),
                    0
            );

            server.createContext("/health", exchange -> {

                boolean available = healthy.get();

                byte[] response =
                        (available ? "UP" : "DOWN")
                                .getBytes(StandardCharsets.UTF_8);

                try {

                    exchange.sendResponseHeaders(
                            available ? 200 : 503,
                            response.length
                    );

                    exchange.getResponseBody()
                            .write(response);

                } finally {

                    exchange.close();
                }
            });

            server.createContext("/service", exchange -> {

                boolean available = healthy.get();

                byte[] response =
                        (available ? serviceId : "UNAVAILABLE")
                                .getBytes(StandardCharsets.UTF_8);

                try {

                    exchange.sendResponseHeaders(
                            available ? 200 : 503,
                            response.length
                    );

                    exchange.getResponseBody()
                            .write(response);

                } finally {

                    exchange.close();
                }
            });

            server.start();
        }

        private int getPort() {

            return server.getAddress().getPort();
        }

        private void setHealthy(boolean available) {

            healthy.set(available);
        }

        @Override
        public void close() {

            if (closed.compareAndSet(false, true)) {

                server.stop(0);
            }
        }
    }
}
