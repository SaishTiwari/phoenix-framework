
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


    @Test
    void shouldStopWhenDeadlineExpiresBeforeNextAttempt() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();
        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return false;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(2),
                        Duration.ofSeconds(5)
                );

        VerificationClock clock =
                () -> currentTime.get() * 1_000_000_000L;

        VerificationDelay delay = duration -> {
            waits.incrementAndGet();
            currentTime.addAndGet((int) duration.toSeconds());
        };

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay,
                        clock
                );

        assertFalse(runner.verify("payment-1"));
        assertEquals(3, checks.get());
        assertEquals(3, waits.get());
    }

    @Test
    void shouldRejectHealthResultAfterDeadline() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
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

        assertFalse(runner.verify("payment-1"));
        assertEquals(1, checks.get());
    }

    @Test
    void shouldLimitRetryDelayToRemainingTime() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger waits = new AtomicInteger();
        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return false;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(3)
                );

        VerificationClock clock =
                () -> currentTime.get() * 1_000_000_000L;

        VerificationDelay delay = duration -> {
            waits.incrementAndGet();

            assertEquals(
                    Duration.ofSeconds(3),
                    duration
            );

            currentTime.addAndGet((int) duration.toSeconds());
        };

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay,
                        clock
                );

        assertFalse(runner.verify("payment-1"));
        assertEquals(1, checks.get());
        assertEquals(1, waits.get());
    }

    @Test
    void shouldSucceedWhenHealthyBeforeDeadline() {
        registerService();

        AtomicInteger checks = new AtomicInteger();
        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = service -> {
            checks.incrementAndGet();
            return checks.get() == 2;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ofSeconds(1),
                        Duration.ofSeconds(5)
                );

        VerificationClock clock =
                () -> currentTime.get() * 1_000_000_000L;

        VerificationDelay delay = duration ->
                currentTime.addAndGet((int) duration.toSeconds());

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay,
                        clock
                );

        assertTrue(runner.verify("payment-1"));
        assertEquals(2, checks.get());
    }


    @Test
    void shouldReturnVerifiedResultAfterThreeAttempts() {
        registerService();

        AtomicInteger checks = new AtomicInteger();

        HealthProbe probe = service ->
                checks.incrementAndGet() == 3;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        5,
                        Duration.ZERO
                );

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        VerificationResult result =
                runner.verifyWithResult("payment-1");

        assertEquals(VerificationStatus.VERIFIED, result.status());
        assertEquals(3, result.attemptsPerformed());
        assertTrue(result.verified());
    }

    @Test
    void shouldReturnAttemptsExhaustedResult() {
        registerService();

        HealthProbe probe = service -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        4,
                        Duration.ZERO
                );

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        VerificationResult result =
                runner.verifyWithResult("payment-1");

        assertEquals(
                VerificationStatus.ATTEMPTS_EXHAUSTED,
                result.status()
        );
        assertEquals(4, result.attemptsPerformed());
        assertFalse(result.verified());
    }

    @Test
    void shouldReturnTimedOutResult() {
        registerService();

        AtomicInteger currentTime = new AtomicInteger();

        HealthProbe probe = service -> {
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

        VerificationResult result =
                runner.verifyWithResult("payment-1");

        assertEquals(VerificationStatus.TIMED_OUT, result.status());
        assertEquals(1, result.attemptsPerformed());
        assertFalse(result.verified());
    }

    @Test
    void shouldReturnInterruptedResult() {
        registerService();

        HealthProbe probe = service -> false;

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(
                        3,
                        Duration.ofSeconds(1)
                );

        VerificationDelay delay = duration -> {
            throw new InterruptedException("Verification interrupted");
        };

        HealthVerificationRunner runner =
                new HealthVerificationRunner(checker, policy, delay);

        try {
            VerificationResult result =
                    runner.verifyWithResult("payment-1");

            assertEquals(
                    VerificationStatus.INTERRUPTED,
                    result.status()
            );
            assertEquals(1, result.attemptsPerformed());
            assertFalse(result.verified());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shouldReturnInterruptedWhenUnhealthyProbeIsInterrupted() {

        registerService();

        HealthProbe probe = service -> {
            Thread.currentThread().interrupt();
            return false;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(1, Duration.ZERO);

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay
                );

        try {
            VerificationResult result =
                    runner.verifyWithResult("payment-1");

            assertEquals(
                    VerificationStatus.INTERRUPTED,
                    result.status()
            );

            assertEquals(1, result.attemptsPerformed());

            assertFalse(result.verified());

            assertTrue(Thread.currentThread().isInterrupted());

        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void shouldReturnInterruptedWhenHealthyProbeIsInterrupted() {

        registerService();

        HealthProbe probe = service -> {
            Thread.currentThread().interrupt();
            return true;
        };

        ActiveHealthChecker checker =
                new ActiveHealthChecker(registry, probe);

        HealthVerificationPolicy policy =
                new HealthVerificationPolicy(1, Duration.ZERO);

        VerificationDelay delay = duration -> {};

        HealthVerificationRunner runner =
                new HealthVerificationRunner(
                        checker,
                        policy,
                        delay
                );

        try {
            VerificationResult result =
                    runner.verifyWithResult("payment-1");

            assertEquals(
                    VerificationStatus.INTERRUPTED,
                    result.status()
            );

            assertEquals(1, result.attemptsPerformed());

            assertFalse(result.verified());

            assertTrue(Thread.currentThread().isInterrupted());

        } finally {
            Thread.interrupted();
        }
    }






}
