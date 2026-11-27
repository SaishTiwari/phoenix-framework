
package com.phoenix.core.process;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ProcessLifecycleManagerTest {

    private static final String SERVICE_ID = "payment-1";

    private final ManagedProcessRegistry registry =
            new ManagedProcessRegistry();

    private final ProcessLifecycleManager manager =
            new ProcessLifecycleManager(
                    registry,
                    Duration.ofSeconds(3)
            );

    @BeforeEach
    void registerProcess() throws Exception {

        String executableName =
                System.getProperty("os.name")
                        .toLowerCase(java.util.Locale.ROOT)
                        .startsWith("windows")
                        ? "java.exe"
                        : "java";

        String javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                executableName
        ).toString();

        String classpath = Path.of(
                TestServiceProcess.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI()
        ).toString();

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        List.of(
                                javaExecutable,
                                "-cp",
                                classpath,
                                TestServiceProcess.class.getName()
                        ),
                        Path.of(".")
                );

        assertTrue(
                registry.register(SERVICE_ID, configuration)
        );
    }

    @AfterEach
    void cleanUp() throws InterruptedException {

        ManagedProcess managedProcess = getManagedProcess();

        Process process = managedProcess.getProcess()
                .orElse(null);

        try {

            manager.stop(SERVICE_ID);

        } finally {

            if (process != null && process.isAlive()) {

                process.destroyForcibly();

                assertTrue(
                        process.waitFor(5, TimeUnit.SECONDS),
                        "Test subprocess could not be terminated"
                );
            }
        }
    }

    private ManagedProcess getManagedProcess() {

        return registry.findById(SERVICE_ID)
                .orElseThrow();
    }

    @Test
    void shouldStartRegisteredProcess() {

        assertTrue(manager.start(SERVICE_ID));

        ManagedProcess managedProcess =
                getManagedProcess();

        assertTrue(managedProcess.isRunning());

        assertTrue(
                managedProcess.getProcess().isPresent()
        );
    }

    @Test
    void shouldStopRunningProcess() {

        assertTrue(manager.start(SERVICE_ID));

        Process process = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertTrue(process.isAlive());

        assertTrue(manager.stop(SERVICE_ID));

        assertFalse(process.isAlive());

        assertFalse(getManagedProcess().isRunning());

        assertTrue(
                getManagedProcess().getProcess().isEmpty()
        );
    }

    @Test
    void shouldRestartRunningProcess() {

        assertTrue(manager.start(SERVICE_ID));

        Process originalProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertTrue(manager.restart(SERVICE_ID));

        Process replacementProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertFalse(originalProcess.isAlive());

        assertTrue(replacementProcess.isAlive());

        assertNotSame(
                originalProcess,
                replacementProcess
        );

        assertNotEquals(
                originalProcess.pid(),
                replacementProcess.pid()
        );
    }

    @Test
    void shouldRestartPreviouslyTerminatedProcess()
            throws InterruptedException {

        assertTrue(manager.start(SERVICE_ID));

        Process originalProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        originalProcess.destroyForcibly();

        assertTrue(
                originalProcess.waitFor(
                        5,
                        TimeUnit.SECONDS
                )
        );

        assertFalse(originalProcess.isAlive());

        assertTrue(manager.restart(SERVICE_ID));

        Process replacementProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertTrue(replacementProcess.isAlive());

        assertNotSame(
                originalProcess,
                replacementProcess
        );
    }

    @Test
    void shouldNotLaunchDuplicateProcess() {

        assertTrue(manager.start(SERVICE_ID));

        Process originalProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertTrue(manager.start(SERVICE_ID));

        Process currentProcess = getManagedProcess()
                .getProcess()
                .orElseThrow();

        assertSame(originalProcess, currentProcess);

        assertEquals(
                originalProcess.pid(),
                currentProcess.pid()
        );
    }

    @Test
    void shouldSuccessfullyStopProcessThatWasNeverStarted() {

        assertTrue(manager.stop(SERVICE_ID));

        assertFalse(getManagedProcess().isRunning());
    }

    @Test
    void shouldRestartProcessThatWasNeverStarted() {

        assertTrue(manager.restart(SERVICE_ID));

        assertTrue(getManagedProcess().isRunning());
    }

    @Test
    void shouldRejectOperationsForUnknownService() {

        assertFalse(manager.start("missing-service"));

        assertFalse(manager.stop("missing-service"));

        assertFalse(manager.restart("missing-service"));
    }

    @Test
    void shouldReturnFalseWhenProcessCannotBeLaunched() {

        ProcessConfiguration invalidConfiguration =
                new ProcessConfiguration(
                        List.of(
                                Path.of(
                                        System.getProperty("java.home"),
                                        "bin",
                                        "phoenix-nonexistent-executable"
                                ).toString()
                        ),
                        Path.of(".")
                );

        assertTrue(
                registry.register(
                        "invalid-service",
                        invalidConfiguration
                )
        );

        assertFalse(manager.start("invalid-service"));

        ManagedProcess invalidProcess =
                registry.findById("invalid-service")
                        .orElseThrow();

        assertFalse(invalidProcess.isRunning());

        assertTrue(
                invalidProcess.getProcess().isEmpty()
        );
    }

    @Test
    void shouldPreserveThreadInterruption() {

        Thread.currentThread().interrupt();

        try {

            assertFalse(manager.start(SERVICE_ID));

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

            assertFalse(getManagedProcess().isRunning());

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldPreventConcurrentDuplicateLaunches()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<Process> first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out"
                    );
                }

                assertTrue(manager.start(SERVICE_ID));

                return getManagedProcess()
                        .getProcess()
                        .orElseThrow();
            });

            Future<Process> second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out"
                    );
                }

                assertTrue(manager.start(SERVICE_ID));

                return getManagedProcess()
                        .getProcess()
                        .orElseThrow();
            });

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS)
            );

            start.countDown();

            Process firstProcess =
                    first.get(5, TimeUnit.SECONDS);

            Process secondProcess =
                    second.get(5, TimeUnit.SECONDS);

            assertSame(firstProcess, secondProcess);

            assertTrue(firstProcess.isAlive());

        } finally {

            start.countDown();
            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void shouldRejectNullRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new ProcessLifecycleManager(
                        null,
                        Duration.ofSeconds(3)
                )
        );
    }

    @Test
    void shouldRejectNullTerminationTimeout() {

        assertThrows(
                NullPointerException.class,
                () -> new ProcessLifecycleManager(
                        registry,
                        null
                )
        );
    }

    @Test
    void shouldRejectNonPositiveTerminationTimeout() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProcessLifecycleManager(
                        registry,
                        Duration.ZERO
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProcessLifecycleManager(
                        registry,
                        Duration.ofSeconds(-1)
                )
        );
    }
}
