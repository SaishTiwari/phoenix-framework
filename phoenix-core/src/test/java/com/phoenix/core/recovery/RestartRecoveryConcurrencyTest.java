
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HealthProbe;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class RestartRecoveryConcurrencyTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final FailureEvent event = new FailureEvent(
            "payment-1",
            FailureType.CRASH,
            "Service process terminated"
    );

    @Test
    void shouldPreserveIsolationDuringSuccessfulVerification()
            throws Exception {

        verifyConcurrentIsolation(
                true,
                "Service is healthy but remains isolated pending reintegration"
        );
    }

    @Test
    void shouldPreserveIsolationWhenVerificationIsExhausted()
            throws Exception {

        verifyConcurrentIsolation(
                false,
                "Restart health verification exhausted after 1 attempts"
        );
    }

    private void verifyConcurrentIsolation(
            boolean healthy,
            String expectedMessage) throws Exception {

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.UNHEALTHY);

        registry.register(service);

        CountDownLatch probeStarted =
                new CountDownLatch(1);

        CountDownLatch allowProbeCompletion =
                new CountDownLatch(1);

        HealthProbe probe = instance -> {

            probeStarted.countDown();

            try {

                if (!allowProbeCompletion.await(
                        5,
                        TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timed out waiting for probe completion"
                    );
                }

                return healthy;

            } catch (InterruptedException exception) {

                Thread.currentThread().interrupt();

                return false;
            }
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        1,
                        Duration.ZERO,
                        Duration.ofSeconds(30)
                );

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay
                );

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        runner
                );

        ExecutorService executor =
                Executors.newSingleThreadExecutor();

        try {

            Future<RecoveryResult> recovery =
                    executor.submit(
                            () -> strategy.recover(event)
                    );

            assertTrue(
                    probeStarted.await(5, TimeUnit.SECONDS)
            );

            service.setStatus(ServiceStatus.ISOLATED);

            allowProbeCompletion.countDown();

            RecoveryResult result =
                    recovery.get(5, TimeUnit.SECONDS);

            assertEquals(
                    RecoveryStatus.PENDING_VERIFICATION,
                    result.status()
            );

            assertFalse(result.successful());

            assertEquals(
                    expectedMessage,
                    result.message()
            );

            assertEquals(
                    ServiceStatus.ISOLATED,
                    service.getStatus()
            );

        } finally {

            allowProbeCompletion.countDown();

            executor.shutdownNow();
        }
    }
}
