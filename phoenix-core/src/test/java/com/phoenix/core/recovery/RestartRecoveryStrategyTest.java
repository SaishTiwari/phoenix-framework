
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HealthProbe;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class RestartRecoveryStrategyTest {

    private final ServiceRegistry registry = new ServiceRegistry();

    private final FailureEvent event = new FailureEvent(
            "payment-1",
            FailureType.CRASH,
            "Service process terminated"
    );

    @Test
    void shouldFailWhenServiceDoesNotExist() {
        AtomicBoolean restarterCalled = new AtomicBoolean(false);

        ServiceRestarter restarter = service -> {
            restarterCalled.set(true);
            return true;
        };

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createHealthChecker(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());
        assertFalse(result.successful());
        assertEquals("payment-1", result.serviceId());
        assertEquals("Service not found in registry", result.message());
        assertFalse(restarterCalled.get());
    }

    @Test
    void shouldFailWhenRestartRequestIsRejected() {
        registerPaymentService();

        ServiceRestarter restarter = service -> false;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createHealthChecker(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.FAILED, result.status());
        assertFalse(result.successful());
        assertEquals("Service restart request failed", result.message());
    }

    @Test
    void shouldReportPendingVerificationWhenHealthCheckFails() {
        registerPaymentService();

        AtomicBoolean restarterCalled = new AtomicBoolean(false);

        ServiceRestarter restarter = service -> {
            assertEquals("payment-1", service.getServiceId());
            restarterCalled.set(true);
            return true;
        };

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createHealthChecker(false)
                );

        RecoveryResult result = strategy.recover(event);

        assertTrue(restarterCalled.get());
        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );
        assertFalse(result.successful());
        assertEquals(
                "Restart accepted; service health not yet verified",
                result.message()
        );
    }

    @Test
    void shouldSucceedWhenRestartedServiceIsHealthy() {
        ServiceInstance service = registerPaymentService();

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createHealthChecker(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(RecoveryStatus.SUCCEEDED, result.status());
        assertTrue(result.successful());
        assertEquals(ServiceStatus.HEALTHY, service.getStatus());
        assertEquals(
                "Service restart verified by health check",
                result.message()
        );
    }

    @Test
    void shouldKeepIsolatedServicePendingReintegration() {
        ServiceInstance service = registerPaymentService();
        service.setStatus(ServiceStatus.ISOLATED);

        ServiceRestarter restarter = instance -> true;

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        restarter,
                        createHealthChecker(true)
                );

        RecoveryResult result = strategy.recover(event);

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );
        assertFalse(result.successful());
        assertEquals(ServiceStatus.ISOLATED, service.getStatus());
        assertEquals(
                "Service is healthy but remains isolated pending reintegration",
                result.message()
        );
    }

    private ServiceInstance registerPaymentService() {
        ServiceInstance service = new ServiceInstance(
                "payment-1",
                "payment-service",
                "localhost",
                8081
        );

        registry.register(service);
        return service;
    }

    private ActiveHealthChecker createHealthChecker(boolean healthy) {
        HealthProbe probe = service -> healthy;
        return new ActiveHealthChecker(registry, probe);
    }
}
