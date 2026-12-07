
package com.phoenix.core;

import com.phoenix.core.config.ConfigurationLoader;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class PhoenixFrameworkLifecycleTest {

    private PhoenixFramework createFramework() {

        Properties properties = new Properties();

        properties.setProperty(
                "monitoring.intervalMillis",
                "50"
        );

        properties.setProperty(
                "monitoring.healthCheckTimeoutMillis",
                "200"
        );

        return new PhoenixFramework(
                new ConfigurationLoader()
                        .load(properties)
        );
    }

    private ProcessConfiguration processConfiguration() {

        String executable =
                System.getProperty("os.name")
                        .toLowerCase(java.util.Locale.ROOT)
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
                        LifecycleTestProcess.class.getName()
                ),
                Path.of(".")
        );
    }

    private void registerManagedService(
            PhoenixFramework phoenix) {

        assertTrue(
                phoenix.registerManagedService(
                        "payment-1",
                        "payment",
                        "127.0.0.1",
                        8081,
                        processConfiguration()
                )
        );
    }

    private void awaitCondition(
            BooleanSupplier condition)
            throws InterruptedException {

        long start = System.nanoTime();

        while (!condition.getAsBoolean()) {

            if (System.nanoTime() - start
                    >= 5_000_000_000L) {

                fail("Condition did not become true");
            }

            Thread.sleep(20);
        }
    }

    @Test
    void shouldStartFramework() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            assertTrue(phoenix.start());

            assertTrue(phoenix.isRunning());

            assertFalse(phoenix.isClosed());
        }
    }

    @Test
    void shouldRejectDuplicateStart() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            assertTrue(phoenix.start());

            assertFalse(phoenix.start());
        }
    }

    @Test
    void shouldPublishFrameworkStartedEvent() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.start();

            assertEquals(
                    1,
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.FRAMEWORK_STARTED
                            )
                            .size()
            );
        }
    }

    @Test
    void shouldPublishOnlyOneStartedEvent() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.start();

            phoenix.start();

            assertEquals(
                    1,
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.FRAMEWORK_STARTED
                            )
                            .size()
            );
        }
    }

    @Test
    void shouldCloseRunningFramework() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.start();

            phoenix.close();

            assertFalse(phoenix.isRunning());

            assertTrue(phoenix.isClosed());

            assertTrue(phoenix.isShutdownCompleted());
        }
    }

    @Test
    void shouldCloseFrameworkWithoutStarting() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.close();

            assertTrue(phoenix.isShutdownCompleted());
        }
    }

    @Test
    void shouldPublishFrameworkStoppedEvent() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.start();

            phoenix.close();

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

    @Test
    void shouldPublishOnlyOneStoppedEvent() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.close();

            phoenix.close();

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

    @Test
    void shouldRejectStartAfterClose() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            phoenix.close();

            assertThrows(
                    IllegalStateException.class,
                    phoenix::start
            );
        }
    }

    @Test
    void shouldLaunchManagedProcess()
            throws Exception {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            awaitCondition(
                    () -> phoenix
                            .getServiceInformation("payment-1")
                            .orElseThrow()
                            .processRunning()
            );

            assertEquals(
                    ServiceStatus.UNKNOWN,
                    phoenix.getServiceStatus("payment-1")
                            .orElseThrow()
            );
        }
    }

    @Test
    void shouldStopManagedProcessIntentionally() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            assertTrue(
                    phoenix.stopManagedService("payment-1")
            );

            assertFalse(
                    phoenix.getServiceInformation("payment-1")
                            .orElseThrow()
                            .processRunning()
            );

            assertEquals(
                    ServiceStatus.ISOLATED,
                    phoenix.getServiceStatus("payment-1")
                            .orElseThrow()
            );
        }
    }

    @Test
    void shouldRestartIntentionallyStoppedProcess() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            assertTrue(
                    phoenix.stopManagedService("payment-1")
            );

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            assertTrue(
                    phoenix.getServiceInformation("payment-1")
                            .orElseThrow()
                            .processRunning()
            );
        }
    }

    @Test
    void shouldTerminateManagedProcessOnClose() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            phoenix.close();

            assertTrue(phoenix.isShutdownCompleted());

            assertFalse(
                    phoenix.getServiceInformation("payment-1")
                            .orElseThrow()
                            .processRunning()
            );
        }
    }

    @Test
    void shouldTerminateMultipleManagedProcesses() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            for (int i = 1; i <= 3; i++) {

                String serviceId = "payment-" + i;

                assertTrue(
                        phoenix.registerManagedService(
                                serviceId,
                                "payment",
                                "127.0.0.1",
                                8080 + i,
                                processConfiguration()
                        )
                );

                assertTrue(
                        phoenix.startManagedService(serviceId)
                );
            }

            phoenix.close();

            assertTrue(phoenix.isShutdownCompleted());

            assertTrue(
                    phoenix.getRegisteredServices()
                            .stream()
                            .noneMatch(
                                    service ->
                                            service.processRunning()
                            )
            );
        }
    }

    @Test
    void shouldStopProcessBeforeDeregistration() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            assertTrue(
                    phoenix.startManagedService("payment-1")
            );

            assertTrue(
                    phoenix.deregisterService("payment-1")
            );

            assertTrue(
                    phoenix.getServiceInformation("payment-1")
                            .isEmpty()
            );
        }
    }

    @Test
    void shouldPreserveInterruptStatusDuringClose() {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            try {

                Thread.currentThread().interrupt();

                phoenix.close();

                assertTrue(
                        Thread.currentThread().isInterrupted()
                );

                assertTrue(phoenix.isShutdownCompleted());

            } finally {

                Thread.interrupted();
            }
        }
    }

    @Test
    void shouldNotMonitorIntentionallyStoppedService()
            throws Exception {

        try (PhoenixFramework phoenix =
                     createFramework()) {

            registerManagedService(phoenix);

            phoenix.start();

            awaitCondition(
                    () -> phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.FRAMEWORK_STARTED
                            )
                            .size() == 1
            );

            Thread.sleep(300);

            assertEquals(
                    ServiceStatus.ISOLATED,
                    phoenix.getServiceStatus("payment-1")
                            .orElseThrow()
            );

            assertTrue(
                    phoenix.getEventTimeline()
                            .getEventsByType(
                                    PhoenixEventType.RECOVERY_STARTED
                            )
                            .isEmpty()
            );
        }
    }
}
