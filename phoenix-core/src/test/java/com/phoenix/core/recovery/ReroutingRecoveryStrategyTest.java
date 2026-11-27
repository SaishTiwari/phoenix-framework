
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

class ReroutingRecoveryStrategyTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final HealthyInstanceSelector selector =
            new HealthyInstanceSelector(registry);

    private final FailureEvent failureEvent =
            new FailureEvent(
                    "payment-1",
                    FailureType.NETWORK,
                    "Service connection failed"
            );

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
    void shouldSucceedWhenReroutingIsSuccessful() {

        ServiceInstance failedService = registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance alternative = registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        AtomicReference<String> reroutedServiceId =
                new AtomicReference<>();

        AtomicReference<ServiceInstance> selectedService =
                new AtomicReference<>();

        ServiceRerouter rerouter = (serviceId, target) -> {
            reroutedServiceId.set(serviceId);
            selectedService.set(target);
            return true;
        };

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                );

        RecoveryResult result =
                strategy.recover(failureEvent);

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertTrue(result.successful());

        assertEquals("payment-1", result.serviceId());

        assertEquals(
                "Service rerouted to payment-2",
                result.message()
        );

        assertEquals(
                "payment-1",
                reroutedServiceId.get()
        );

        assertSame(alternative, selectedService.get());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                failedService.getStatus()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                alternative.getStatus()
        );
    }

    @Test
    void shouldFailWhenNoHealthyAlternativeExists() {

        registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", 8082,
                ServiceStatus.ISOLATED
        );

        AtomicInteger routingCalls = new AtomicInteger();

        ServiceRerouter rerouter = (serviceId, target) -> {
            routingCalls.incrementAndGet();
            return true;
        };

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                );

        RecoveryResult result =
                strategy.recover(failureEvent);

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
    void shouldFailWhenReroutingRequestFails() {

        ServiceInstance failedService = registerService(
                "payment-1", 8081,
                ServiceStatus.UNHEALTHY
        );

        registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        AtomicInteger routingCalls = new AtomicInteger();

        ServiceRerouter rerouter = (serviceId, target) -> {
            routingCalls.incrementAndGet();
            return false;
        };

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                );

        RecoveryResult result =
                strategy.recover(failureEvent);

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertFalse(result.successful());

        assertEquals(
                "Service rerouting request failed",
                result.message()
        );

        assertEquals(1, routingCalls.get());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                failedService.getStatus()
        );
    }

    @Test
    void shouldFailWhenOriginalServiceIsNotRegistered() {

        registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        AtomicInteger routingCalls = new AtomicInteger();

        ServiceRerouter rerouter = (serviceId, target) -> {
            routingCalls.incrementAndGet();
            return true;
        };

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                );

        RecoveryResult result =
                strategy.recover(failureEvent);

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertFalse(result.successful());

        assertEquals(0, routingCalls.get());
    }

    @Test
    void shouldPreserveIsolationAfterSuccessfulRerouting() {

        ServiceInstance failedService = registerService(
                "payment-1", 8081,
                ServiceStatus.ISOLATED
        );

        registerService(
                "payment-2", 8082,
                ServiceStatus.HEALTHY
        );

        ServiceRerouter rerouter =
                (serviceId, target) -> true;

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        rerouter
                );

        RecoveryResult result =
                strategy.recover(failureEvent);

        assertEquals(
                RecoveryStatus.SUCCEEDED,
                result.status()
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                failedService.getStatus()
        );
    }

    @Test
    void shouldRejectNullFailureEvent() {

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        selector,
                        (serviceId, target) -> true
                );

        assertThrows(
                NullPointerException.class,
                () -> strategy.recover(null)
        );
    }

    @Test
    void shouldRejectNullInstanceSelector() {

        assertThrows(
                NullPointerException.class,
                () -> new ReroutingRecoveryStrategy(
                        null,
                        (serviceId, target) -> true
                )
        );
    }

    @Test
    void shouldRejectNullServiceRerouter() {

        assertThrows(
                NullPointerException.class,
                () -> new ReroutingRecoveryStrategy(
                        selector,
                        null
                )
        );
    }
}
