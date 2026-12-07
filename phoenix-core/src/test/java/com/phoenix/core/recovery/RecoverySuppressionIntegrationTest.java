
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryConfiguration;
import com.phoenix.core.config.RecoveryPolicy;
import com.phoenix.core.config.ServiceRecoveryPolicies;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RecoverySuppressionIntegrationTest {

    private static final String PRIMARY_ID = "payment-1";
    private static final String ALTERNATIVE_ID = "payment-2";

    private ServiceRegistry registry;
    private InMemoryServiceRerouter rerouter;

    private ServiceInstance primary;
    private ServiceInstance alternative;

    private RecoveryEngine engine;
    private RecoveryTracker tracker;
    private RecoveryCoordinator coordinator;

    private AtomicInteger reroutingExecutions;
    private AtomicInteger restartExecutions;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        rerouter = new InMemoryServiceRerouter(registry);

        primary = new ServiceInstance(
                PRIMARY_ID,
                "payment",
                "127.0.0.1",
                9001
        );

        alternative = new ServiceInstance(
                ALTERNATIVE_ID,
                "payment",
                "127.0.0.1",
                9002
        );

        primary.setStatus(ServiceStatus.UNHEALTHY);
        alternative.setStatus(ServiceStatus.HEALTHY);

        registry.register(primary);
        registry.register(alternative);

        reroutingExecutions = new AtomicInteger();
        restartExecutions = new AtomicInteger();

        engine = new RecoveryEngine();

        engine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    reroutingExecutions.incrementAndGet();

                    boolean successful = rerouter.reroute(
                            event.getServiceId(),
                            alternative
                    );

                    return new RecoveryResult(
                            event.getServiceId(),
                            successful,
                            successful
                                    ? "Service rerouted"
                                    : "Alternative unavailable"
                    );
                }
        );

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    restartExecutions.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            true,
                            "Simulated restart completed"
                    );
                }
        );

        configureCoordinator(Duration.ZERO);
    }

    @Test
    void shouldExecuteInitialRecovery() {

        RecoveryResult result =
                coordinator.coordinate(networkFailure());

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertEquals(1, reroutingExecutions.get());

        assertEquals(
                1,
                statistics().totalAttempts()
        );

        assertEquals(
                1,
                statistics().successfulAttempts()
        );

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isPresent()
        );
    }

    @Test
    void shouldSuppressRepeatedRecoveryOperations() {

        coordinator.coordinate(networkFailure());

        for (int i = 0; i < 100; i++) {

            coordinator.coordinate(networkFailure());
        }

        assertEquals(1, reroutingExecutions.get());

        assertEquals(
                100,
                coordinator.getSuppressedRecoveryCount()
        );

        assertEquals(
                1,
                statistics().totalAttempts()
        );

        assertEquals(
                1,
                statistics().successfulAttempts()
        );

        assertEquals(
                0,
                statistics().failedAttempts()
        );
    }

    @Test
    void shouldSuppressBeforeCooldownCheck() {

        configureCoordinator(Duration.ofMinutes(1));

        coordinator.coordinate(networkFailure());

        assertTrue(tracker.isInCooldown(PRIMARY_ID));

        coordinator.coordinate(networkFailure());

        assertEquals(
                1,
                coordinator.getSuppressedRecoveryCount()
        );

        assertEquals(
                0,
                statistics().cooldownRejections()
        );

        assertEquals(
                1,
                statistics().totalAttempts()
        );
    }

    @Test
    void shouldNotRecordSuppressionAsFailedRecovery() {

        coordinator.coordinate(networkFailure());

        RecoveryResult result =
                coordinator.coordinate(networkFailure());

        assertTrue(
                result.message().contains(
                        "Recovery suppressed"
                )
        );

        assertEquals(
                0,
                statistics().failedAttempts()
        );

        assertEquals(
                1.0,
                statistics().successRate(),
                0.000001
        );
    }

    @Test
    void shouldReleaseRecoveryReservationAfterSuppression() {

        coordinator.coordinate(networkFailure());

        coordinator.coordinate(networkFailure());

        assertFalse(
                coordinator.isRecoveryInProgress(PRIMARY_ID)
        );

        assertFalse(
                coordinator.isOperationInProgress(PRIMARY_ID)
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldAllowLifecycleOperationAfterSuppression() {

        coordinator.coordinate(networkFailure());

        coordinator.coordinate(networkFailure());

        AtomicInteger lifecycleExecutions =
                new AtomicInteger();

        boolean executed =
                coordinator.executeLifecycleOperation(
                        PRIMARY_ID,
                        () -> {

                            lifecycleExecutions.incrementAndGet();

                            return true;
                        }
                );

        assertTrue(executed);

        assertEquals(
                1,
                lifecycleExecutions.get()
        );
    }

    @Test
    void shouldReconsiderRecoveryWhenAlternativeBecomesUnhealthy() {

        coordinator.coordinate(networkFailure());

        alternative.setStatus(ServiceStatus.UNHEALTHY);

        RecoveryResult result =
                coordinator.coordinate(networkFailure());

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertEquals(2, reroutingExecutions.get());

        assertEquals(
                2,
                statistics().totalAttempts()
        );

        assertEquals(
                1,
                statistics().failedAttempts()
        );

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );
    }

    @Test
    void shouldRespectCooldownWhenAlternativeBecomesInvalid() {

        configureCoordinator(Duration.ofMinutes(1));

        coordinator.coordinate(networkFailure());

        alternative.setStatus(ServiceStatus.UNHEALTHY);

        coordinator.coordinate(networkFailure());

        assertEquals(1, reroutingExecutions.get());

        assertEquals(
                1,
                statistics().cooldownRejections()
        );

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );
    }

    @Test
    void shouldRemoveAlternativeAfterPrimaryRecovers() {

        coordinator.coordinate(networkFailure());

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isPresent()
        );

        primary.setStatus(ServiceStatus.HEALTHY);

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldExecuteNewRecoveryAfterFailback() {

        coordinator.coordinate(networkFailure());

        coordinator.coordinate(networkFailure());

        primary.setStatus(ServiceStatus.HEALTHY);

        assertTrue(
                rerouter.resolveAlternative(PRIMARY_ID)
                        .isEmpty()
        );

        primary.setStatus(ServiceStatus.UNHEALTHY);

        RecoveryResult result =
                coordinator.coordinate(networkFailure());

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertEquals(2, reroutingExecutions.get());

        assertEquals(
                2,
                statistics().successfulAttempts()
        );

        assertEquals(
                1,
                coordinator.getSuppressedRecoveryCount()
        );
    }

    @Test
    void shouldNotSuppressRestartWhenAlternativeExists() {

        coordinator.coordinate(networkFailure());

        RecoveryResult result =
                coordinator.coordinate(
                        new FailureEvent(
                                PRIMARY_ID,
                                FailureType.CRASH,
                                "Simulated process termination"
                        )
                );

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertEquals(1, restartExecutions.get());

        assertEquals(
                2,
                statistics().totalAttempts()
        );

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );
    }

    @Test
    void shouldNotSuppressRecoveryForIsolatedService() {

        coordinator.coordinate(networkFailure());

        primary.setStatus(ServiceStatus.ISOLATED);

        coordinator.coordinate(networkFailure());

        assertEquals(1, reroutingExecutions.get());

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );

        assertEquals(
                1,
                statistics().totalAttempts()
        );
    }

    @Test
    void shouldNotSuppressRecoveryForDeregisteredService() {

        coordinator.coordinate(networkFailure());

        registry.deregister(PRIMARY_ID);

        coordinator.coordinate(networkFailure());

        assertEquals(1, reroutingExecutions.get());

        assertEquals(
                0,
                coordinator.getSuppressedRecoveryCount()
        );
    }

    @Test
    void shouldKeepStatisticsIndependentAcrossServices() {

        coordinator.coordinate(networkFailure());

        coordinator.coordinate(networkFailure());

        RecoveryStatistics alternativeStatistics =
                coordinator.getStatistics(ALTERNATIVE_ID);

        assertEquals(
                0,
                alternativeStatistics.totalAttempts()
        );

        assertEquals(
                0,
                alternativeStatistics.successfulAttempts()
        );

        assertEquals(
                0,
                alternativeStatistics.failedAttempts()
        );

        assertEquals(
                1,
                statistics().totalAttempts()
        );
    }

    private void configureCoordinator(Duration cooldown) {

        tracker = new RecoveryTracker(
                new RecoveryConfiguration(cooldown)
        );

        coordinator = new RecoveryCoordinator(
                registry,
                engine,
                tracker,
                new RecoverySuppressionPolicy(
                        RecoveryPolicy.defaults(),
                        ServiceRecoveryPolicies.empty(),
                        rerouter
                )
        );
    }

    private FailureEvent networkFailure() {

        return new FailureEvent(
                PRIMARY_ID,
                FailureType.NETWORK,
                "Simulated network unavailability"
        );
    }

    private RecoveryStatistics statistics() {

        return coordinator.getStatistics(PRIMARY_ID);
    }
}
