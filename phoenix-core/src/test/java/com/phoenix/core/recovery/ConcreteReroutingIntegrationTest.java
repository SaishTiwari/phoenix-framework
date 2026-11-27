
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConcreteReroutingIntegrationTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final RecoveryEngine recoveryEngine =
            new RecoveryEngine();

    private final HealthyInstanceSelector selector =
            new HealthyInstanceSelector(registry);

    private final InMemoryServiceRerouter rerouter =
            new InMemoryServiceRerouter(registry);

    @BeforeEach
    void configureRecoveryEngine() {

        recoveryEngine.registerStrategy(
                FailureType.NETWORK,
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                )
        );

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(registry)
        );
    }

    private ServiceInstance registerService(
            String serviceId,
            int port,
            ServiceStatus status) {

        ServiceInstance service = new ServiceInstance(
                serviceId,
                "payment-service",
                "localhost",
                port
        );

        service.setStatus(status);
        registry.register(service);

        return service;
    }

    private FailureEvent networkFailure(String serviceId) {

        return new FailureEvent(
                serviceId,
                FailureType.NETWORK,
                "Service connection failed"
        );
    }

    @Test
    void shouldCreateActualRoutingEntryAfterRecovery() {

        ServiceInstance failedService = registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        RecoveryResult result = recoveryEngine.recover(
                networkFailure("payment-1")
        );

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertSame(
                alternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(1, rerouter.size());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                failedService.getStatus()
        );
    }

    @Test
    void shouldNotCreateRouteWithoutHealthyAlternative() {

        registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", 8082,
                ServiceStatus.ISOLATED
        );

        RecoveryResult result = recoveryEngine.recover(
                networkFailure("payment-1")
        );

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldReplaceRouteWhenFirstAlternativeFails() {

        registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance firstAlternative = registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        ServiceInstance secondAlternative = registerService(
                "payment-3", 8083,
                ServiceStatus.HEALTHY
        );

        RecoveryResult firstRecovery =
                recoveryEngine.recover(
                        networkFailure("payment-1")
                );

        assertTrue(firstRecovery.successful());

        assertSame(
                firstAlternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        firstAlternative.setStatus(
                ServiceStatus.UNHEALTHY
        );

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        RecoveryResult secondRecovery =
                recoveryEngine.recover(
                        networkFailure("payment-1")
                );

        assertTrue(secondRecovery.successful());

        assertSame(
                secondAlternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(1, rerouter.size());
    }

    @Test
    void shouldRerouteWithoutRemovingOriginalIsolation() {

        ServiceInstance failedService = registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        FailureEvent timeoutEvent = new FailureEvent(
                "payment-1",
                FailureType.TIMEOUT,
                "Heartbeat timeout"
        );

        RecoveryResult isolationResult =
                recoveryEngine.recover(timeoutEvent);

        assertTrue(isolationResult.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                failedService.getStatus()
        );

        RecoveryResult reroutingResult =
                recoveryEngine.recover(
                        networkFailure("payment-1")
                );

        assertTrue(reroutingResult.successful());

        assertSame(
                alternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                failedService.getStatus()
        );
    }

    @Test
    void shouldInvalidateRouteWhenTargetIsIsolated() {

        registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        assertTrue(
                recoveryEngine.recover(
                        networkFailure("payment-1")
                ).successful()
        );

        FailureEvent timeoutEvent = new FailureEvent(
                "payment-2",
                FailureType.TIMEOUT,
                "Heartbeat timeout"
        );

        assertTrue(
                recoveryEngine.recover(timeoutEvent)
                        .successful()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                alternative.getStatus()
        );

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }
}
