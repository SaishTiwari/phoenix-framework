
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HttpHealthProbe;
import com.phoenix.core.process.ManagedProcess;
import com.phoenix.core.process.ManagedProcessRegistry;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.process.ProcessLifecycleManager;
import com.phoenix.core.process.TestHttpServiceProcess;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class ProcessRestartIntegrationTest {

    private static final String SERVICE_ID = "payment-1";

    private final ServiceRegistry serviceRegistry =
            new ServiceRegistry();

    private final ManagedProcessRegistry processRegistry =
            new ManagedProcessRegistry();

    private final ProcessLifecycleManager lifecycleManager =
            new ProcessLifecycleManager(
                    processRegistry,
                    Duration.ofSeconds(3)
            );

    private int findAvailablePort() throws Exception {

        try (ServerSocket socket = new ServerSocket(
                0,
                1,
                InetAddress.getByName("127.0.0.1"))) {

            return socket.getLocalPort();
        }
    }

    private ProcessConfiguration createConfiguration(
            int port) throws Exception {

        String executableName =
                System.getProperty("os.name")
                        .toLowerCase(Locale.ROOT)
                        .startsWith("windows")
                        ? "java.exe"
                        : "java";

        String javaExecutable = Path.of(
                System.getProperty("java.home"),
                "bin",
                executableName
        ).toString();

        String classpath = Path.of(
                TestHttpServiceProcess.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI()
        ).toString();

        return new ProcessConfiguration(
                List.of(
                        javaExecutable,
                        "-cp",
                        classpath,
                        TestHttpServiceProcess.class.getName(),
                        String.valueOf(port)
                ),
                Path.of(".")
        );
    }

    @Test
    void shouldRecoverCrashedHttpService()
            throws Exception {

        int port = findAvailablePort();

        ServiceInstance service = new ServiceInstance(
                SERVICE_ID,
                "payment-service",
                "127.0.0.1",
                port
        );

        serviceRegistry.register(service);

        assertTrue(
                processRegistry.register(
                        SERVICE_ID,
                        createConfiguration(port)
                )
        );

        ManagedProcess managedProcess =
                processRegistry.findById(SERVICE_ID)
                        .orElseThrow();

        ActiveHealthChecker healthChecker =
                new ActiveHealthChecker(
                        serviceRegistry,
                        new HttpHealthProbe(Duration.ofSeconds(2))
                );

        HealthVerificationPolicy verificationPolicy =
                new HealthVerificationPolicy(
                        30,
                        Duration.ofMillis(200),
                        Duration.ofSeconds(15)
                );

        HealthVerificationRunner verificationRunner =
                new HealthVerificationRunner(
                        healthChecker,
                        verificationPolicy,
                        new ThreadVerificationDelay()
                );

        RecoveryEngine recoveryEngine =
                new RecoveryEngine();

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                new RestartRecoveryStrategy(
                        serviceRegistry,
                        new ProcessServiceRestarter(
                                lifecycleManager
                        ),
                        verificationRunner
                )
        );

        try {

            // Start the original HTTP service.

            assertTrue(
                    lifecycleManager.start(SERVICE_ID)
            );

            Process originalProcess =
                    managedProcess.getProcess()
                            .orElseThrow();

            // Verify initial application readiness.

            assertTrue(
                    verificationRunner.verify(SERVICE_ID),
                    "Original HTTP service did not become healthy"
            );

            assertTrue(
                    healthChecker.checkHealth(SERVICE_ID)
            );

            assertEquals(
                    ServiceStatus.HEALTHY,
                    service.getStatus()
            );

            // Inject a real process crash.

            originalProcess.destroyForcibly();

            assertTrue(
                    originalProcess.waitFor(
                            5,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(originalProcess.isAlive());

            // Confirm that the HTTP endpoint is unavailable.

            assertFalse(
                    healthChecker.checkHealth(SERVICE_ID)
            );

            assertEquals(
                    ServiceStatus.UNHEALTHY,
                    service.getStatus()
            );

            // Trigger Phoenix restart recovery.

            FailureEvent failureEvent = new FailureEvent(
                    SERVICE_ID,
                    FailureType.CRASH,
                    "Managed service process terminated"
            );

            RecoveryResult recoveryResult =
                    recoveryEngine.recover(failureEvent);

            assertEquals(
                    RecoveryStatus.SUCCEEDED,
                    recoveryResult.status(),
                    recoveryResult.message()
            );

            // Verify replacement process creation.

            Process replacementProcess =
                    managedProcess.getProcess()
                            .orElseThrow();

            assertNotSame(
                    originalProcess,
                    replacementProcess
            );

            assertTrue(replacementProcess.isAlive());

            assertFalse(originalProcess.isAlive());

            // Verify actual HTTP availability.

            assertTrue(
                    healthChecker.probeHealth(SERVICE_ID)
            );

            assertEquals(
                    ServiceStatus.HEALTHY,
                    service.getStatus()
            );

        } finally {

            Process remainingProcess =
                    managedProcess.getProcess()
                            .orElse(null);

            try {

                lifecycleManager.stop(SERVICE_ID);

            } finally {

                if (remainingProcess != null
                        && remainingProcess.isAlive()) {

                    remainingProcess.destroyForcibly();

                    assertTrue(
                            remainingProcess.waitFor(
                                    5,
                                    TimeUnit.SECONDS
                            ),
                            "Failed to terminate test process"
                    );
                }
            }
        }
    }
}
