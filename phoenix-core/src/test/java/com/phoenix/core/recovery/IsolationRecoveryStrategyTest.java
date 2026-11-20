
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IsolationRecoveryStrategyTest {

    @Test
    void shouldIsolateRegisteredService() {
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.UNHEALTHY);
        registry.register(service);

        IsolationRecoveryStrategy strategy =
                new IsolationRecoveryStrategy(registry);

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.TIMEOUT,
                "Heartbeat timeout exceeded"
        );

        RecoveryResult result = strategy.recover(event);

        assertTrue(result.successful());
        assertEquals("payment-1", result.serviceId());
        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
        assertNotNull(registry.findById("payment-1"));
        assertEquals(
                "Service marked as isolated in registry",
                result.message()
        );
    }

    @Test
    void shouldFailWhenServiceDoesNotExist() {
        ServiceRegistry registry = new ServiceRegistry();

        IsolationRecoveryStrategy strategy =
                new IsolationRecoveryStrategy(registry);

        FailureEvent event = new FailureEvent(
                "unknown-service",
                FailureType.TIMEOUT,
                "Heartbeat timeout exceeded"
        );

        RecoveryResult result = strategy.recover(event);

        assertFalse(result.successful());
        assertEquals("unknown-service", result.serviceId());
        assertEquals(
                "Service not found in registry",
                result.message()
        );
    }

    @Test
    void shouldHandleAlreadyIsolatedService() {
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.ISOLATED);
        registry.register(service);

        IsolationRecoveryStrategy strategy =
                new IsolationRecoveryStrategy(registry);

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.TIMEOUT,
                "Heartbeat timeout exceeded"
        );

        RecoveryResult result = strategy.recover(event);

        assertTrue(result.successful());
        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );
        assertEquals(
                "Service is already isolated",
                result.message()
        );
    }
}
