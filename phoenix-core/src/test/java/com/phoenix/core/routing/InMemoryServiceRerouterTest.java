
package com.phoenix.core.routing;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class InMemoryServiceRerouterTest {

    private final ServiceRegistry registry =
            new ServiceRegistry();

    private final InMemoryServiceRerouter rerouter =
            new InMemoryServiceRerouter(registry);

    private ServiceInstance registerService(
            String serviceId,
            String serviceName,
            int port,
            ServiceStatus status) {

        ServiceInstance service = new ServiceInstance(
                serviceId,
                serviceName,
                "localhost",
                port
        );

        service.setStatus(status);
        registry.register(service);

        return service;
    }

    private ServiceInstance registerFailedService() {

        return registerService(
                "payment-1",
                "payment-service",
                8081,
                ServiceStatus.UNHEALTHY
        );
    }

    private ServiceInstance registerHealthyAlternative() {

        return registerService(
                "payment-2",
                "payment-service",
                8082,
                ServiceStatus.HEALTHY
        );
    }

    @Test
    void shouldStoreAndResolveValidRoute() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        Optional<ServiceInstance> result =
                rerouter.resolveAlternative("payment-1");

        assertTrue(result.isPresent());
        assertSame(alternative, result.get());
        assertEquals(1, rerouter.size());
    }

    @Test
    void shouldRejectUnknownOriginalService() {

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertFalse(
                rerouter.reroute("missing-service", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectRoutingToSameInstance() {

        ServiceInstance service = registerService(
                "payment-1",
                "payment-service",
                8081,
                ServiceStatus.HEALTHY
        );

        assertFalse(
                rerouter.reroute("payment-1", service)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectUnregisteredAlternative() {

        registerFailedService();

        ServiceInstance alternative = new ServiceInstance(
                "payment-2",
                "payment-service",
                "localhost",
                8082
        );

        alternative.setStatus(ServiceStatus.HEALTHY);

        assertFalse(
                rerouter.reroute("payment-1", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectUnrelatedService() {

        registerFailedService();

        ServiceInstance alternative = registerService(
                "order-1",
                "order-service",
                8082,
                ServiceStatus.HEALTHY
        );

        assertFalse(
                rerouter.reroute("payment-1", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectUnhealthyAlternative() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        alternative.setStatus(ServiceStatus.UNHEALTHY);

        assertFalse(
                rerouter.reroute("payment-1", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectIsolatedAlternative() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        alternative.setStatus(ServiceStatus.ISOLATED);

        assertFalse(
                rerouter.reroute("payment-1", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRejectAlternativeWithUnknownStatus() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        alternative.setStatus(ServiceStatus.UNKNOWN);

        assertFalse(
                rerouter.reroute("payment-1", alternative)
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRemoveRouteWhenAlternativeBecomesUnhealthy() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        alternative.setStatus(ServiceStatus.UNHEALTHY);

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRemoveRouteWhenAlternativeBecomesIsolated() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        alternative.setStatus(ServiceStatus.ISOLATED);

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRemoveRouteWhenAlternativeIsDeregistered() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        registry.deregister("payment-2");

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldRemoveRouteWhenOriginalIsDeregistered() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        registry.deregister("payment-1");

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldReplaceExistingRoutingDecision() {

        registerFailedService();

        ServiceInstance firstAlternative =
                registerHealthyAlternative();

        ServiceInstance secondAlternative = registerService(
                "payment-3",
                "payment-service",
                8083,
                ServiceStatus.HEALTHY
        );

        assertTrue(
                rerouter.reroute("payment-1", firstAlternative)
        );

        assertTrue(
                rerouter.reroute("payment-1", secondAlternative)
        );

        assertSame(
                secondAlternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(1, rerouter.size());
    }

    @Test
    void shouldClearExistingRoute() {

        registerFailedService();

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertTrue(
                rerouter.reroute("payment-1", alternative)
        );

        assertTrue(rerouter.clearRoute("payment-1"));

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertEquals(0, rerouter.size());
    }

    @Test
    void shouldReturnFalseWhenClearingMissingRoute() {

        assertFalse(rerouter.clearRoute("payment-1"));
    }

    @Test
    void shouldReturnEmptyWhenNoRouteExists() {

        assertTrue(
                rerouter.resolveAlternative("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectNullRegistry() {

        assertThrows(
                NullPointerException.class,
                () -> new InMemoryServiceRerouter(null)
        );
    }

    @Test
    void shouldRejectNullArguments() {

        ServiceInstance alternative =
                registerHealthyAlternative();

        assertThrows(
                NullPointerException.class,
                () -> rerouter.reroute(null, alternative)
        );

        assertThrows(
                NullPointerException.class,
                () -> rerouter.reroute("payment-1", null)
        );

        assertThrows(
                NullPointerException.class,
                () -> rerouter.resolveAlternative(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> rerouter.clearRoute(null)
        );
    }
}
