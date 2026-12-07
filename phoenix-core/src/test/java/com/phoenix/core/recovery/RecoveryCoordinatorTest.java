
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryCoordinatorTest {

    private ServiceRegistry registry;

    private RecoveryEngine recoveryEngine;

    private RecoveryCoordinator coordinator;

    private AtomicInteger recoveryCalls;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        recoveryEngine = new RecoveryEngine();

        coordinator = new RecoveryCoordinator(
                registry,
                recoveryEngine
        );

        recoveryCalls = new AtomicInteger();

        recoveryEngine.registerStrategy(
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

    private ServiceInstance registerService(
            String serviceId,
            ServiceStatus status) {

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        "payment",
                        "localhost",
                        8081
                );

        service.setStatus(status);

        registry.register(service);

        return service;
    }

    private FailureEvent failure(String serviceId) {

        return new FailureEvent(
                serviceId,
                FailureType.CRASH,
                "Controlled service failure"
        );
    }

    @Test
    void shouldCoordinateRecoveryForRegisteredService() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult result =
                coordinator.coordinate(
                        failure("payment-1")
                );

        assertTrue(result.successful());

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldRejectUnregisteredService() {

        RecoveryResult result =
                coordinator.coordinate(
                        failure("unknown-service")
                );

        assertFalse(result.successful());

        assertTrue(
                result.message().contains("unregistered")
        );

        assertEquals(0, recoveryCalls.get());
    }

    @Test
    void shouldSkipAlreadyIsolatedService() {

        ServiceInstance service =
                registerService(
                        "payment-1",
                        ServiceStatus.ISOLATED
                );

        RecoveryResult result =
                coordinator.coordinate(
                        failure("payment-1")
                );

        assertFalse(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(0, recoveryCalls.get());
    }

    @Test
    void shouldForwardOriginalFailureEvent() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        AtomicReference<FailureEvent> received =
                new AtomicReference<>();

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    received.set(event);

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Recovered"
                    );
                }
        );

        FailureEvent original =
                failure("payment-1");

        coordinator.coordinate(original);

        assertSame(original, received.get());
    }

    @Test
    void shouldPreserveSuccessfulRecoveryResult() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult expected =
                new RecoveryResult(
                        "payment-1",
                        RecoveryStatus.SUCCEEDED,
                        "Restart verified"
                );

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                event -> expected
        );

        assertSame(
                expected,
                coordinator.coordinate(
                        failure("payment-1")
                )
        );
    }

    @Test
    void shouldPreserveFailedRecoveryResult() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult expected =
                new RecoveryResult(
                        "payment-1",
                        RecoveryStatus.FAILED,
                        "Restart unsuccessful"
                );

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                event -> expected
        );

        assertSame(
                expected,
                coordinator.coordinate(
                        failure("payment-1")
                )
        );
    }

    @Test
    void shouldPreservePendingVerificationResult() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult expected =
                new RecoveryResult(
                        "payment-1",
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Waiting for health verification"
                );

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                event -> expected
        );

        assertSame(
                expected,
                coordinator.coordinate(
                        failure("payment-1")
                )
        );
    }

    @Test
    void shouldSupportDifferentFailureTypes() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        recoveryEngine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    recoveryCalls.incrementAndGet();

                    return new RecoveryResult(
                            event.getServiceId(),
                            RecoveryStatus.SUCCEEDED,
                            "Rerouted"
                    );
                }
        );

        RecoveryResult result =
                coordinator.coordinate(
                        new FailureEvent(
                                "payment-1",
                                FailureType.NETWORK,
                                "Connection unavailable"
                        )
                );

        assertTrue(result.successful());

        assertEquals("Rerouted", result.message());

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldHandleMissingRecoveryStrategy() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult result =
                coordinator.coordinate(
                        new FailureEvent(
                                "payment-1",
                                FailureType.UNKNOWN,
                                "Unknown failure"
                        )
                );

        assertFalse(result.successful());

        assertEquals(0, recoveryCalls.get());
    }

    @Test
    void shouldRejectDeregisteredService() {

        registerService(
                "payment-1",
                ServiceStatus.UNHEALTHY
        );

        registry.deregister("payment-1");

        RecoveryResult result =
                coordinator.coordinate(
                        failure("payment-1")
                );

        assertFalse(result.successful());

        assertEquals(0, recoveryCalls.get());
    }

    @Test
    void shouldSupportUnknownServiceStatus() {

        registerService(
                "payment-1",
                ServiceStatus.UNKNOWN
        );

        assertTrue(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertEquals(1, recoveryCalls.get());
    }

    @Test
    void shouldRejectNullFailureEvent() {

        assertThrows(
                NullPointerException.class,
                () -> coordinator.coordinate(null)
        );
    }

    @Test
    void shouldRejectNullRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryCoordinator(
                        null,
                        recoveryEngine
                )
        );
    }

    @Test
    void shouldRejectNullRecoveryEngine() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryCoordinator(
                        registry,
                        null
                )
        );
    }
}
