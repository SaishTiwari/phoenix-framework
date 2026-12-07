
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class RecoveryLifecycleCoordinationTest {

    private RecoveryEngine engine;
    private RecoveryCoordinator coordinator;

    @BeforeEach
    void setUp() {

        ServiceRegistry registry =
                new ServiceRegistry();

        registry.register(
                new ServiceInstance(
                        "payment-1",
                        "payment",
                        "localhost",
                        8081
                )
        );

        engine = new RecoveryEngine();

        coordinator = new RecoveryCoordinator(
                registry,
                engine
        );

        engine.registerStrategy(
                FailureType.CRASH,
                event -> new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.SUCCEEDED,
                        "Recovered"
                )
        );
    }

    private RecoveryResult recover() {

        return coordinator.coordinate(
                new FailureEvent(
                        "payment-1",
                        FailureType.CRASH,
                        "Controlled termination"
                )
        );
    }

    private void await(CountDownLatch latch) {

        try {

            assertTrue(
                    latch.await(5, TimeUnit.SECONDS)
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(exception);
        }
    }

    @Test
    void shouldExecuteLifecycleOperation() {

        assertTrue(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> true
                )
        );
    }

    @Test
    void shouldTrackActiveLifecycleOperation() {

        assertTrue(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> coordinator.isOperationInProgress(
                                "payment-1"
                        )
                )
        );

        assertFalse(
                coordinator.isOperationInProgress("payment-1")
        );
    }

    @Test
    void shouldRejectRecoveryDuringLifecycleOperation() {

        assertTrue(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> {

                            assertFalse(
                                    recover().successful()
                            );

                            return true;
                        }
                )
        );
    }

    @Test
    void shouldRejectLifecycleOperationDuringRecovery()
            throws Exception {

        CountDownLatch entered =
                new CountDownLatch(1);

        CountDownLatch release =
                new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    entered.countDown();

                    await(release);

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Recovered"
                    );
                }
        );

        try (var executor =
                     Executors.newSingleThreadExecutor()) {

            var future = executor.submit(this::recover);

            try {

                await(entered);

                assertFalse(
                        coordinator.executeLifecycleOperation(
                                "payment-1",
                                () -> true
                        )
                );

            } finally {

                release.countDown();
            }

            assertTrue(
                    future.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }
    }

    @Test
    void shouldAllowIndependentServiceOperations() {

        assertTrue(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> coordinator.executeLifecycleOperation(
                                "payment-2",
                                () -> true
                        )
                )
        );
    }

    @Test
    void shouldReleaseOperationAfterException() {

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> {

                            throw new IllegalStateException(
                                    "Controlled exception"
                            );
                        }
                )
        );

        assertFalse(
                coordinator.isOperationInProgress("payment-1")
        );

        assertTrue(recover().successful());
    }

    @Test
    void shouldReleaseOperationAfterFalseResult() {

        assertFalse(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> false
                )
        );

        assertTrue(recover().successful());
    }

    @Test
    void shouldRejectOverlappingLifecycleOperations() {

        assertTrue(
                coordinator.executeLifecycleOperation(
                        "payment-1",
                        () -> {

                            assertFalse(
                                    coordinator.executeLifecycleOperation(
                                            "payment-1",
                                            () -> true
                                    )
                            );

                            return true;
                        }
                )
        );
    }

    @Test
    void shouldAllowRecoveryAfterLifecycleOperationCompletes() {

        coordinator.executeLifecycleOperation(
                "payment-1",
                () -> true
        );

        assertTrue(recover().successful());
    }

    @Test
    void shouldPreserveInterruption() {

        try {

            Thread.currentThread().interrupt();

            assertFalse(
                    coordinator.executeLifecycleOperation(
                            "payment-1",
                            () -> true
                    )
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }
}
