
package com.phoenix.core.recovery;

import com.phoenix.core.config.*;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ServicePolicyRecoveryIntegrationTest {

    private final AtomicInteger restartCalls =
            new AtomicInteger();

    private final AtomicInteger isolationCalls =
            new AtomicInteger();

    private final AtomicInteger reroutingCalls =
            new AtomicInteger();

    private final Map<RecoveryAction, RecoveryStrategy>
            strategies = Map.of(

            RecoveryAction.RESTART,
            event -> {

                restartCalls.incrementAndGet();

                return new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.SUCCEEDED,
                        "Restarted"
                );
            },

            RecoveryAction.ISOLATE,
            event -> {

                isolationCalls.incrementAndGet();

                return new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.SUCCEEDED,
                        "Isolated"
                );
            },

            RecoveryAction.REROUTE,
            event -> {

                reroutingCalls.incrementAndGet();

                return new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.SUCCEEDED,
                        "Rerouted"
                );
            }
    );

    private RecoveryEngine createEngine(
            Properties properties) {

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(properties);

        PolicyDrivenRecoveryStrategy dispatcher =
                new PolicyDrivenRecoveryStrategy(
                        configuration.recoveryPolicy(),
                        configuration.serviceRecoveryPolicies(),
                        strategies
                );

        RecoveryEngine engine =
                new RecoveryEngine();

        for (FailureType failureType : FailureType.values()) {

            engine.registerStrategy(
                    failureType,
                    dispatcher
            );
        }

        return engine;
    }

    private FailureEvent failure(
            String serviceId,
            FailureType failureType) {

        return new FailureEvent(
                serviceId,
                failureType,
                "Controlled failure"
        );
    }

    @Test
    void shouldExecuteDifferentActionsForSameFailureType() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "RESTART"
        );

        properties.setProperty(
                "service.inventory-1.recovery.strategy.TIMEOUT",
                "REROUTE"
        );

        RecoveryEngine engine =
                createEngine(properties);

        assertTrue(
                engine.recover(
                        failure(
                                "payment-1",
                                FailureType.TIMEOUT
                        )
                ).successful()
        );

        assertTrue(
                engine.recover(
                        failure(
                                "inventory-1",
                                FailureType.TIMEOUT
                        )
                ).successful()
        );

        assertTrue(
                engine.recover(
                        failure(
                                "notification-1",
                                FailureType.TIMEOUT
                        )
                ).successful()
        );

        assertEquals(1, restartCalls.get());
        assertEquals(1, reroutingCalls.get());
        assertEquals(1, isolationCalls.get());
    }

    @Test
    void shouldUseGlobalPolicyForUnspecifiedFailureType() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "RESTART"
        );

        RecoveryEngine engine =
                createEngine(properties);

        assertTrue(
                engine.recover(
                        failure(
                                "payment-1",
                                FailureType.NETWORK
                        )
                ).successful()
        );

        assertEquals(1, reroutingCalls.get());
        assertEquals(0, restartCalls.get());
    }

    @Test
    void shouldDisableRecoveryForSpecificService() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.CRASH",
                "NONE"
        );

        RecoveryEngine engine =
                createEngine(properties);

        RecoveryResult result =
                engine.recover(
                        failure(
                                "payment-1",
                                FailureType.CRASH
                        )
                );

        assertFalse(result.successful());

        assertTrue(
                result.message().contains("disabled by policy")
        );

        assertEquals(0, restartCalls.get());
        assertEquals(0, isolationCalls.get());
        assertEquals(0, reroutingCalls.get());
    }

    @Test
    void shouldNotDisableRecoveryForOtherServices() {

        Properties properties = new Properties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.CRASH",
                "NONE"
        );

        RecoveryEngine engine =
                createEngine(properties);

        assertFalse(
                engine.recover(
                        failure(
                                "payment-1",
                                FailureType.CRASH
                        )
                ).successful()
        );

        assertTrue(
                engine.recover(
                        failure(
                                "inventory-1",
                                FailureType.CRASH
                        )
                ).successful()
        );

        assertEquals(1, restartCalls.get());
    }

    @Test
    void shouldOverrideGloballyDisabledRecovery() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "NONE"
        );

        properties.setProperty(
                "service.payment-1.recovery.strategy.CRASH",
                "RESTART"
        );

        RecoveryEngine engine =
                createEngine(properties);

        assertTrue(
                engine.recover(
                        failure(
                                "payment-1",
                                FailureType.CRASH
                        )
                ).successful()
        );

        assertFalse(
                engine.recover(
                        failure(
                                "inventory-1",
                                FailureType.CRASH
                        )
                ).successful()
        );

        assertEquals(1, restartCalls.get());
    }

    @Test
    void shouldRejectMissingServiceSpecificImplementation() {

        RecoveryPolicy global =
                new RecoveryPolicy(Map.of());

        ServiceRecoveryPolicies overrides =
                new ServiceRecoveryPolicies(
                        Map.of(
                                "payment-1",
                                new RecoveryPolicy(
                                        Map.of(
                                                FailureType.CRASH,
                                                RecoveryAction.RESTART
                                        )
                                )
                        )
                );

        assertThrows(
                IllegalArgumentException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        global,
                        overrides,
                        Map.of()
                )
        );
    }

    @Test
    void shouldPreserveBackwardCompatibleConstructor() {

        PolicyDrivenRecoveryStrategy dispatcher =
                new PolicyDrivenRecoveryStrategy(
                        RecoveryPolicy.defaults(),
                        strategies
                );

        assertTrue(
                dispatcher.getServicePolicies()
                        .overrides()
                        .isEmpty()
        );

        assertTrue(
                dispatcher.recover(
                        failure(
                                "payment-1",
                                FailureType.CRASH
                        )
                ).successful()
        );

        assertEquals(1, restartCalls.get());
    }

    @Test
    void shouldRejectNullServicePolicies() {

        assertThrows(
                NullPointerException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        RecoveryPolicy.defaults(),
                        null,
                        strategies
                )
        );
    }
}
