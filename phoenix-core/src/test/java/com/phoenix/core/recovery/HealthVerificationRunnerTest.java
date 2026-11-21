
package com.phoenix.core.recovery;

import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HealthProbe;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class HealthVerificationRunnerTest {

    private final ServiceRegistry registry = new ServiceRegistry();

    private void registerService() {
        registry.register(new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        ));
    }

    @Test
    void shouldSucceedOnFirstAttempt() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return true;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(3, Duration.ofMillis(100));

        VerificationDelay delay = duration -> waits.incrementAndGet();

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        assertTrue(runner.verify("payment-1"));
        assertEquals(1, checks.get());
        assertEquals(0, waits.get());
    }

    @Test
    void shouldRetryUntilServiceBecomesHealthy() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();

        HealthProbe probe = service ->
                checks.incrementAndGet() == 3;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(5, Duration.ofSeconds(1));

        VerificationDelay delay = duration -> waits.incrementAndGet();

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        assertTrue(runner.verify("payment-1"));
        assertEquals(3, checks.get());
        assertEquals(2, waits.get());
    }

    @Test
    void shouldStopAfterMaximumAttempts() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return false;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(4, Duration.ofMillis(200));

        VerificationDelay delay = duration -> waits.incrementAndGet();

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        assertFalse(runner.verify("payment-1"));
        assertEquals(4, checks.get());
        assertEquals(3, waits.get());
    }

    @Test
    void shouldReturnFalseForUnknownService() {
        AtomicInteger waits = new AtomicInteger();

        HealthProbe probe = service -> true;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(1, Duration.ZERO);

        VerificationDelay delay = duration -> waits.incrementAndGet();

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        assertFalse(runner.verify("unknown-service"));
        assertEquals(0, waits.get());
    }

    @Test
    void shouldPreserveInterruptStatusWhenDelayIsInterrupted() {
        registerService();

        AtomicInteger checks = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return false;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(3, Duration.ofSeconds(1));

        VerificationDelay delay = duration -> {
            throw new InterruptedException("Interrupted during verification");
        };

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        try {
            assertFalse(runner.verify("payment-1"));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1, checks.get());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectNullServiceId() {
        HealthProbe probe = service -> true;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(2, Duration.ZERO);

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        assertThrows(
                NullPointerException.class,
                () -> runner.verify(null)
        );
    }
}
