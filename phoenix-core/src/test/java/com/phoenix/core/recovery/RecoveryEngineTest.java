
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryEngineTest {

    @Test
    void shouldExecuteRegisteredIsolationStrategy() {
        ServiceRegistry registry = new ServiceRegistry();

        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.UNHEALTHY);
        registry.register(service);

        RecoveryEngine engine = new RecoveryEngine();

        engine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(registry)
        );

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.TIMEOUT,
                "Heartbeat timeout exceeded"
        );

        RecoveryResult result = engine.recover(event);

        assertTrue(result.successful());
        assertEquals("payment-1", result.serviceId());
        assertEquals(
                ServiceStatus.ISOLATED,
                registry.findById("payment-1").getStatus()
        );
    }

    @Test
    void shouldFailWhenNoStrategyIsRegistered() {
        RecoveryEngine engine = new RecoveryEngine();

        FailureEvent event = new FailureEvent(
                "payment-1",
                FailureType.NETWORK,
                "Connection refused"
        );

        RecoveryResult result = engine.recover(event);

        assertFalse(result.successful());
        assertTrue(
                result.message().contains("No recovery strategy registered")
        );
    }

    @Test
    void shouldRejectNullFailureEvent() {
        RecoveryEngine engine = new RecoveryEngine();

        assertThrows(
                NullPointerException.class,
                () -> engine.recover(null)
        );
    }

    @Test
    void shouldRejectNullStrategyRegistration() {
        RecoveryEngine engine = new RecoveryEngine();

        assertThrows(
                NullPointerException.class,
                () -> engine.registerStrategy(FailureType.TIMEOUT, null)
        );

        assertThrows(
                NullPointerException.class,
                () -> engine.registerStrategy(null, event ->
                        new RecoveryResult(
                                event.getServiceId(),
                                true,
                                "Recovered"
                        )
                )
        );
    }
}
