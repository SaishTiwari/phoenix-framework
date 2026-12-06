
package com.phoenix.core.recovery;

import com.phoenix.core.config.RecoveryAction;
import com.phoenix.core.config.RecoveryPolicy;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PolicyDrivenRecoveryStrategyTest {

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

    private FailureEvent failure(FailureType type) {

        return new FailureEvent(
                "payment-1",
                type,
                "Controlled failure"
        );
    }

    private PolicyDrivenRecoveryStrategy defaultStrategy() {

        return new PolicyDrivenRecoveryStrategy(
                RecoveryPolicy.defaults(),
                strategies
        );
    }

    @Test
    void shouldSelectRestartForCrash() {

        RecoveryResult result =
                defaultStrategy().recover(
                        failure(FailureType.CRASH)
                );

        assertTrue(result.successful());

        assertEquals(1, restartCalls.get());
        assertEquals(0, isolationCalls.get());
        assertEquals(0, reroutingCalls.get());
    }

    @Test
    void shouldSelectIsolationForTimeout() {

        RecoveryResult result =
                defaultStrategy().recover(
                        failure(FailureType.TIMEOUT)
                );

        assertTrue(result.successful());

        assertEquals(1, isolationCalls.get());
        assertEquals(0, restartCalls.get());
        assertEquals(0, reroutingCalls.get());
    }

    @Test
    void shouldSelectReroutingForNetworkFailure() {

        RecoveryResult result =
                defaultStrategy().recover(
                        failure(FailureType.NETWORK)
                );

        assertTrue(result.successful());

        assertEquals(1, reroutingCalls.get());
        assertEquals(0, restartCalls.get());
        assertEquals(0, isolationCalls.get());
    }

    @Test
    void shouldSelectIsolationForDependencyFailure() {

        assertTrue(
                defaultStrategy().recover(
                        failure(FailureType.DEPENDENCY)
                ).successful()
        );

        assertEquals(1, isolationCalls.get());
    }

    @Test
    void shouldNotExecuteRecoveryForNoneAction() {

        RecoveryResult result =
                defaultStrategy().recover(
                        failure(FailureType.UNKNOWN)
                );

        assertFalse(result.successful());

        assertTrue(
                result.message()
                        .contains("disabled by policy")
        );

        assertEquals(0, restartCalls.get());
        assertEquals(0, isolationCalls.get());
        assertEquals(0, reroutingCalls.get());
    }

    @Test
    void shouldRespectCustomPolicyOverride() {

        RecoveryPolicy policy =
                RecoveryPolicy.defaults()
                        .withOverrides(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.REROUTE
                                )
                        );

        PolicyDrivenRecoveryStrategy strategy =
                new PolicyDrivenRecoveryStrategy(
                        policy,
                        strategies
                );

        assertTrue(
                strategy.recover(
                        failure(FailureType.CRASH)
                ).successful()
        );

        assertEquals(1, reroutingCalls.get());
        assertEquals(0, restartCalls.get());
    }

    @Test
    void shouldPreserveUnderlyingRecoveryResult() {

        RecoveryResult expected =
                new RecoveryResult(
                        "payment-1",
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Waiting for health verification"
                );

        PolicyDrivenRecoveryStrategy strategy =
                new PolicyDrivenRecoveryStrategy(
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.RESTART
                                )
                        ),
                        Map.of(
                                RecoveryAction.RESTART,
                                event -> expected
                        )
                );

        assertSame(
                expected,
                strategy.recover(
                        failure(FailureType.CRASH)
                )
        );
    }

    @Test
    void shouldRejectMissingRecoveryImplementation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        RecoveryPolicy.defaults(),
                        Map.of()
                )
        );
    }

    @Test
    void shouldAllowEmptyStrategiesWhenRecoveryDisabled() {

        PolicyDrivenRecoveryStrategy strategy =
                new PolicyDrivenRecoveryStrategy(
                        new RecoveryPolicy(Map.of()),
                        Map.of()
                );

        assertFalse(
                strategy.recover(
                        failure(FailureType.CRASH)
                ).successful()
        );
    }

    @Test
    void shouldRejectImplementationForNoneAction() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        new RecoveryPolicy(Map.of()),
                        Map.of(
                                RecoveryAction.NONE,
                                event -> null
                        )
                )
        );
    }

    @Test
    void shouldRejectNullRecoveryResult() {

        PolicyDrivenRecoveryStrategy strategy =
                new PolicyDrivenRecoveryStrategy(
                        new RecoveryPolicy(
                                Map.of(
                                        FailureType.CRASH,
                                        RecoveryAction.RESTART
                                )
                        ),
                        Map.of(
                                RecoveryAction.RESTART,
                                event -> null
                        )
                );

        assertThrows(
                NullPointerException.class,
                () -> strategy.recover(
                        failure(FailureType.CRASH)
                )
        );
    }

    @Test
    void shouldRejectNullConstructorArguments() {

        assertThrows(
                NullPointerException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        null,
                        strategies
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new PolicyDrivenRecoveryStrategy(
                        RecoveryPolicy.defaults(),
                        null
                )
        );
    }

    @Test
    void shouldRejectNullFailureEvent() {

        assertThrows(
                NullPointerException.class,
                () -> defaultStrategy().recover(null)
        );
    }

    @Test
    void shouldIntegrateWithRecoveryEngine() {

        RecoveryEngine engine =
                new RecoveryEngine();

        PolicyDrivenRecoveryStrategy strategy =
                defaultStrategy();

        for (FailureType type : FailureType.values()) {

            engine.registerStrategy(type, strategy);
        }

        assertTrue(
                engine.recover(
                        failure(FailureType.CRASH)
                ).successful()
        );

        assertTrue(
                engine.recover(
                        failure(FailureType.NETWORK)
                ).successful()
        );

        assertEquals(1, restartCalls.get());
        assertEquals(1, reroutingCalls.get());
    }
}
