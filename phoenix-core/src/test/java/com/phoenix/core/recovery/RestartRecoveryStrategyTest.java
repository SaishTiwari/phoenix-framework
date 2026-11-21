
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RestartRecoveryStrategyTest {

    private final ServiceRegistry registry = new ServiceRegistry();

    private final FailureEvent event = new FailureEvent(
            "payment-1",
            FailureType.CRASH,
            "Service process terminated"
    );

    @Test
    void shouldFailWhenServiceDoesNotExist() {
        AtomicBoolean restarterCalled = new AtomicBoolean(false);

        ServiceRestarter restarter = service -> {
            restarterCalled.set(true);
            return true;
        };

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createVerificationRunner(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());
        assertFalse(result.successful());
        assertEquals("payment-1", result.serviceId());
        assertEquals("Service not found in registry", result.message());
        assertFalse(restarterCalled.get());
    }

    @Test
    void shouldFailWhenRestartRequestIsRejected() {
        registerPaymentService();

        ServiceRestarter restarter = service -> false;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createVerificationRunner(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());
        assertFalse(result.successful());
        assertEquals(
                "Service restart request failed",
                result.message()
        );
    }

    @Test
    void shouldReportPendingWhenHealthChecksAreExhausted() {
        ServiceInstance service = registerPaymentService();

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createVerificationRunner(false)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );

        assertFalse(result.successful());
        assertEquals(ServiceStatus.UNHEALTHY, service.getStatus());
        assertEquals(
                "Restart health verification exhausted after 3 attempts",
                result.message()
        );
    }

    @Test
    void shouldSucceedWhenRestartedServiceIsHealthy() {
        ServiceInstance service = registerPaymentService();

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createVerificationRunner(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.SUCCEEDED, result.status());
        assertTrue(result.successful());
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
        assertEquals(
                "Service restart verified by health checks",
                result.message()
        );
    }

    @Test
    void shouldKeepIsolatedServicePendingReintegration() {
        ServiceInstance service = registerPaymentService();
        service.setStatus(ServiceStatus.ISOLATED);

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createVerificationRunner(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );

        assertFalse(result.successful());
        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
        assertEquals(
                "Service is healthy but remains isolated pending reintegration",
                result.message()
        );
    }

    @Test
    void shouldRetryHealthChecksUntilServiceRecovers() {
        ServiceInstance service = registerPaymentService();

        AtomicInteger healthChecks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();

        HealthProbe probe = instance ->
                healthChecks.incrementAndGet() == 3;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofMillis(100)
                );

        VerificationDelay delay = duration ->
                waits.incrementAndGet();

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

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.SUCCEEDED, result.status());
        assertTrue(result.successful());
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
        assertEquals(3, healthChecks.get());
        assertEquals(2, waits.get());
    }

    @Test
    void shouldFailWhenVerificationTimesOut() {
        ServiceInstance service = registerPaymentService();

        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = instance -> {
            currentTime.set(6);
            return true;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5)
                );

        VerificationClock clock =
                () -> currentTime.get() * 1_000_000_000L;

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay,
                        clock
                );

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        runner
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());
        assertFalse(result.successful());
        assertEquals(
                "Restart verification timed out after 1 health checks",
                result.message()
        );

        // Current limitation: the checker updates the registry
        // before the runner rejects the late health result.
        assertEquals(ServiceStatus.UNKNOWN, service.getStatus());    }

    @Test
    void shouldFailWhenVerificationIsInterrupted() {
        registerPaymentService();

        HealthProbe probe = instance -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofSeconds(1)
                );

        VerificationDelay delay = duration -> {
            throw new InterruptedException("Interrupted");
        };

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

        try {
            RecoveryResult result = strategy.recover(event);

            assertEquals(RecoveryStatus.FAILED, result.status());
            assertFalse(result.successful());
            assertEquals(
                    "Restart verification interrupted after 1 health checks",
                    result.message()
            );
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }



    @Test
    void shouldNotMarkServiceHealthyWhenProbeFinishesAfterDeadline() {
        ServiceInstance service = registerPaymentService();
        service.setStatus(ServiceStatus.UNHEALTHY);

        AtomicInteger currentTime = new AtomicInteger();
        AtomicInteger healthChecks = new AtomicInteger();

        HealthProbe probe = instance -> {
            healthChecks.incrementAndGet();
            currentTime.set(6);
            return true;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5)
                );

        VerificationClock clock =
                () -> currentTime.get() * 1_000_000_000L;

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay,
                        clock
                );

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        runner
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());

        assertEquals(
                "Restart verification timed out after 1 health checks",
                result.message()
        );

        assertEquals(1, healthChecks.get());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );
    }


    private ServiceInstance registerPaymentService() {
        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);
        return service;
    }

    private HealthVerificationRunner createVerificationRunner(
            boolean healthy) {

        HealthProbe probe = service -> healthy;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ZERO
                );

        VerificationDelay delay = duration -> {};

        return new HealthVerificationRunner(
                checker,
                policy,
                delay
        );
    }
}
