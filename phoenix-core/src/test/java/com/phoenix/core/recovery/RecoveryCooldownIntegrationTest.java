
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryCooldownIntegrationTest {

    private ServiceRegistry registry;

    private RecoveryEngine engine;

    private RecoveryCoordinator coordinator;

    private AtomicLong clock;

    private AtomicInteger recoveryCalls;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        engine = new RecoveryEngine();

        clock = new AtomicLong();

        recoveryCalls = new AtomicInteger();

        RecoveryTracker tracker =
                new RecoveryTracker(
                        RecoveryConfiguration.defaults(),
                        clock::get
                );

        coordinator = new RecoveryCoordinator(
                registry,
                engine,
                tracker
        );

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    recoveryCalls.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Recovery completed"
                    );
                }
        );
    }

    private void register(String serviceId) {

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        "payment",
                        "localhost",
                        8081
                );

        service.setStatus(ServiceStatus.UNHEALTHY);

        registry.register(service);
    }

    private RecoveryResult recover(String serviceId) {

        return coordinator.coordinate(
                new FailureEvent(
                        serviceId,
                        FailureType.CRASH,
                        "Controlled failure"
                )
        );
    }

    private void advance(long seconds) {

        clock.addAndGet(
                Duration.ofSeconds(seconds).toNanos()
        );
    }

    @Test
    void shouldAllowFirstRecoveryAttempt() {

        register("payment-1");

        assertTrue(
                recover("payment-1").successful()
        );

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldRejectRecoveryDuringCooldown() {

        register("payment-1");

        assertTrue(
                recover("payment-1").successful()
        );

        RecoveryResult rejected =
                recover("payment-1");

        assertFalse(rejected.successful());

        assertTrue(
                rejected.message().contains("cooldown")
        );

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldAllowRecoveryAfterCooldownExpires() {

        register("payment-1");

        recover("payment-1");

        advance(30);

        assertTrue(
                recover("payment-1").successful()
        );

        assertEquals(2, recoveryCalls.get());
    }

    @Test
    void shouldPreventRecoveryStorm() {

        register("payment-1");

        assertTrue(
                recover("payment-1").successful()
        );

        for (int i = 0; i < 100; i++) {

            assertFalse(
                    recover("payment-1").successful()
            );
        }

        RecoveryStatistics statistics =
                coordinator.getStatistics("payment-1");

        assertEquals(1, recoveryCalls.get());

        assertEquals(1, statistics.totalAttempts());

        assertEquals(
                100,
                statistics.cooldownRejections()
        );
    }

    @Test
    void shouldAllowIndependentServiceRecovery() {

        register("payment-1");

        register("payment-2");

        assertTrue(
                recover("payment-1").successful()
        );

        assertTrue(
                recover("payment-2").successful()
        );

        assertEquals(2, recoveryCalls.get());
    }

    @Test
    void shouldApplyCooldownAfterFailedRecovery() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    recoveryCalls.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.FAILED,
                            "Restart failed"
                    );
                }
        );

        assertFalse(
                recover("payment-1").successful()
        );

        assertFalse(
                recover("payment-1").successful()
        );

        assertEquals(1, recoveryCalls.get());

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .failedAttempts()
        );
    }

    @Test
    void shouldApplyCooldownAfterRecoveryException() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    throw new IllegalStateException(
                            "Unexpected recovery error"
                    );
                }
        );

        assertThrows(
                IllegalStateException.class,
                () -> recover("payment-1")
        );

        RecoveryResult result =
                recover("payment-1");

        assertFalse(result.successful());

        assertTrue(
                result.message().contains("cooldown")
        );

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .failedAttempts()
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldApplyCooldownAfterPendingVerification() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Verification pending"
                )
        );

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                recover("payment-1").status()
        );

        assertFalse(
                recover("payment-1").successful()
        );

        assertEquals(
                1,
                coordinator.getStatistics("payment-1")
                        .pendingVerificationAttempts()
        );
    }

    @Test
    void shouldNotCountUnknownServiceAsExecutedRecovery() {

        assertFalse(
                recover("unknown").successful()
        );

        assertEquals(
                0,
                coordinator.getStatistics("unknown")
                        .totalAttempts()
        );
    }

    @Test
    void shouldReleaseReservationAfterCooldownRejection() {

        register("payment-1");

        recover("payment-1");

        recover("payment-1");

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }
}
