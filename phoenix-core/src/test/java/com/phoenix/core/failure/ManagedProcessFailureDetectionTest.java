
package com.phoenix.core.failure;

import com.phoenix.core.event.*;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.process.ManagedProcess;
import com.phoenix.core.process.ManagedProcessRegistry;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ManagedProcessFailureDetectionTest {

    private ServiceRegistry registry;

    private ManagedProcessRegistry processRegistry;

    private InMemoryEventStore eventStore;

    private CentralizedEventPublisher publisher;

    private AutomatedFailureDetector detector;

    private AtomicBoolean healthy;

    private AtomicInteger probeCalls;

    private ServiceInstance service;

    private final List<Process> processes =
            new ArrayList<>();

    @BeforeEach
    void setUp() {

        eventStore = new InMemoryEventStore(100);

        publisher =
                new CentralizedEventPublisher(eventStore);

        registry = new ServiceRegistry(publisher);

        processRegistry = new ManagedProcessRegistry();

        healthy = new AtomicBoolean(true);

        probeCalls = new AtomicInteger();

        service = new ServiceInstance(
                "payment-1",
                "payment",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.HEALTHY);

        registry.register(service);

        detector = new AutomatedFailureDetector(
                registry,
                new HeartbeatMonitor(registry, 15000),
                new ActiveHealthChecker(
                        registry,
                        instance -> {

                            probeCalls.incrementAndGet();

                            return healthy.get();
                        }
                ),
                processRegistry,
                publisher
        );
    }

    @AfterEach
    void tearDown() throws InterruptedException {

        for (Process process : processes) {

            if (process.isAlive()) {

                process.destroyForcibly();

                assertTrue(
                        process.waitFor(
                                5,
                                TimeUnit.SECONDS
                        )
                );
            }
        }
    }

    private String javaExecutable() {

        String executable =
                System.getProperty("os.name")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("windows")
                        ? "java.exe"
                        : "java";

        return Path.of(
                System.getProperty("java.home"),
                "bin",
                executable
        ).toString();
    }

    private ManagedProcess registerManagedProcess() {

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        List.of(
                                javaExecutable(),
                                "-version"
                        ),
                        Path.of(".")
                );

        assertTrue(
                processRegistry.register(
                        "payment-1",
                        configuration
                )
        );

        return processRegistry.findById("payment-1")
                .orElseThrow();
    }

    private Process attachTerminatedProcess()
            throws Exception {

        ManagedProcess managed =
                registerManagedProcess();

        Process process =
                new ProcessBuilder(
                        javaExecutable(),
                        "-version"
                )
                        .redirectOutput(
                                ProcessBuilder.Redirect.DISCARD
                        )
                        .redirectError(
                                ProcessBuilder.Redirect.DISCARD
                        )
                        .start();

        processes.add(process);

        assertTrue(
                managed.compareAndSetProcess(
                        null,
                        process
                )
        );

        assertTrue(
                process.waitFor(
                        5,
                        TimeUnit.SECONDS
                )
        );

        assertFalse(process.isAlive());

        return process;
    }

    private long countEvents(PhoenixEventType type) {

        return eventStore.snapshot()
                .stream()
                .filter(event -> event.type() == type)
                .count();
    }

    @Test
    void shouldClassifyTerminatedManagedProcessAsCrash()
            throws Exception {

        attachTerminatedProcess();

        FailureEvent event =
                detector.detect("payment-1")
                        .orElseThrow();

        assertEquals(
                FailureType.CRASH,
                event.getFailureType()
        );
    }

    @Test
    void shouldMarkTerminatedServiceUnhealthy()
            throws Exception {

        attachTerminatedProcess();

        detector.detect("payment-1");

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }

    @Test
    void shouldPrioritizeProcessTerminationOverHealthProbe()
            throws Exception {

        attachTerminatedProcess();

        healthy.set(true);

        assertEquals(
                FailureType.CRASH,
                detector.detect("payment-1")
                        .orElseThrow()
                        .getFailureType()
        );

        assertEquals(0, probeCalls.get());
    }

    @Test
    void shouldNotClassifyUnstartedProcessAsCrash() {

        registerManagedProcess();

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(1, probeCalls.get());
    }

    @Test
    void shouldUseNormalDetectionForUnstartedProcess() {

        registerManagedProcess();

        healthy.set(false);

        assertEquals(
                FailureType.NETWORK,
                detector.detect("payment-1")
                        .orElseThrow()
                        .getFailureType()
        );
    }

    @Test
    void shouldPreserveDetectionForUnmanagedServices() {

        healthy.set(false);

        assertEquals(
                FailureType.NETWORK,
                detector.detect("payment-1")
                        .orElseThrow()
                        .getFailureType()
        );
    }

    @Test
    void shouldSkipIsolatedTerminatedService()
            throws Exception {

        attachTerminatedProcess();

        service.setStatus(ServiceStatus.ISOLATED);

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(
                0,
                countEvents(
                        PhoenixEventType.FAILURE_DETECTED
                )
        );
    }

    @Test
    void shouldSkipDeregisteredTerminatedService()
            throws Exception {

        attachTerminatedProcess();

        registry.deregister("payment-1");

        assertTrue(
                detector.detect("payment-1").isEmpty()
        );
    }

    @Test
    void shouldPublishProcessTerminationEvidence()
            throws Exception {

        attachTerminatedProcess();

        detector.detect("payment-1");

        PhoenixEvent event =
                eventStore.snapshot()
                        .stream()
                        .filter(item ->
                                item.type()
                                        == PhoenixEventType.FAILURE_DETECTED
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "PROCESS_TERMINATED",
                event.metadata().get("evidence")
        );

        assertEquals(
                "true",
                event.metadata().get("processTerminated")
        );

        assertEquals(
                "false",
                event.metadata().get("healthProbePerformed")
        );
    }

    @Test
    void shouldPublishCrashClassification()
            throws Exception {

        attachTerminatedProcess();

        detector.detect("payment-1");

        PhoenixEvent event =
                eventStore.snapshot()
                        .stream()
                        .filter(item ->
                                item.type()
                                        == PhoenixEventType.FAILURE_CLASSIFIED
                        )
                        .findFirst()
                        .orElseThrow();

        assertEquals(
                "CRASH",
                event.metadata().get("failureType")
        );
    }

    @Test
    void shouldPreserveInterruptionDuringCrashDetection()
            throws Exception {

        attachTerminatedProcess();

        try {

            Thread.currentThread().interrupt();

            assertTrue(
                    detector.detect("payment-1").isEmpty()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertEquals(
                    ServiceStatus.HEALTHY,
                    service.getStatus()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectNullProcessRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new AutomatedFailureDetector(
                        registry,
                        new HeartbeatMonitor(
                                registry,
                                15000
                        ),
                        new ActiveHealthChecker(
                                registry,
                                instance -> true
                        ),
                        null,
                        publisher
                )
        );
    }
}
