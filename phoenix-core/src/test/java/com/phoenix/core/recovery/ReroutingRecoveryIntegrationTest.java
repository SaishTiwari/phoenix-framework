
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.ServiceRerouter;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ReroutingRecoveryIntegrationTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final RecoveryEngine recoveryEngine =
            new RecoveryEngine();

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

    @Test
    void shouldDelegateNetworkFailureToReroutingStrategy() {

        ServiceInstance failedService = registerService(
                "payment-1",
                8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2",
                8082,
                ServiceStatus.HEALTHY
        );

        AtomicReference<ServiceInstance> selectedService =
                new AtomicReference<>();

        ServiceRerouter rerouter = (serviceId, target) -> {
            selectedService.set(target);
            return true;
        };

        HealthyInstanceSelector selector =
                new HealthyInstanceSelector(registry);

        recoveryEngine.registerStrategy(
                FailureType.NETWORK,
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                )
        );

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.NETWORK,
                "Connection failure"
        );

        RecoveryResult result =
                recoveryEngine.recover(event);

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertSame(
                alternative,
                selectedService.get()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                failedService.getStatus()
        );
    }

    @Test
    void shouldPropagateFailedReroutingResult() {

        registerService(
                "payment-1",
                8081,
                ServiceStatus.UNHEALTHY
        );

        AtomicInteger routingCalls = new AtomicInteger();

        ServiceRerouter rerouter = (serviceId, target) -> {
            routingCalls.incrementAndGet();
            return true;
        };

        recoveryEngine.registerStrategy(
                FailureType.NETWORK,
                new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        rerouter
                )
        );

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.NETWORK,
                "Connection failure"
        );

        RecoveryResult result =
                recoveryEngine.recover(event);

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertFalse(result.successful());

        assertEquals(
                "No healthy alternative service instance found",
                result.message()
        );

        assertEquals(0, routingCalls.get());
    }

    @Test
    void shouldSupportIsolationAndReroutingTogether() {

        ServiceInstance failedService = registerService(
                "payment-1",
                8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2",
                8082,
                ServiceStatus.HEALTHY
        );

        AtomicReference<ServiceInstance> selectedService =
                new AtomicReference<>();

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(registry)
        );

        recoveryEngine.registerStrategy(
                FailureType.NETWORK,
                new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        (serviceId, target) -> {
                            selectedService.set(target);
                            return true;
                        }
                )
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

        FailureEvent networkEvent = new FailureEvent(
                "payment-1",
                FailureType.NETWORK,
                "Connection failure"
        );

        RecoveryResult reroutingResult =
                recoveryEngine.recover(networkEvent);

        assertTrue(reroutingResult.successful());

        assertSame(
                alternative,
                selectedService.get()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                failedService.getStatus()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                alternative.getStatus()
        );
    }
}
