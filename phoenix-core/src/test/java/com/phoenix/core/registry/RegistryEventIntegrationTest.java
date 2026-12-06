
package com.phoenix.core.registry;

import com.phoenix.core.event.CentralizedEventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.InMemoryEventStore;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RegistryEventIntegrationTest {

    private final InMemoryEventStore eventStore =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(eventStore);

    private final ServiceRegistry registry =
            new ServiceRegistry(publisher);

    private ServiceInstance createService() {

        return new ServiceInstance(
                "payment-1",
                "payment",
                "localhost",
                8081
        );
    }

    private PhoenixEvent latestEvent() {

        return eventStore.snapshot().getLast();
    }

    @Test
    void shouldPublishServiceRegistrationEvent() {

        ServiceInstance service = createService();

        registry.register(service);

        assertSame(
                service,
                registry.findById("payment-1")
        );

        assertEquals(1, eventStore.size());

        PhoenixEvent event = latestEvent();

        assertEquals(
                PhoenixEventType.SERVICE_REGISTERED,
                event.type()
        );

        assertEquals(
                EventSeverity.INFO,
                event.severity()
        );

        assertEquals("payment-1", event.serviceId());

        assertEquals(
                "payment",
                event.metadata().get("serviceName")
        );

        assertEquals(
                "localhost",
                event.metadata().get("host")
        );

        assertEquals(
                "8081",
                event.metadata().get("port")
        );

        assertEquals(
                "false",
                event.metadata().get("replaced")
        );
    }

    @Test
    void shouldPublishReplacementRegistrationEvent() {

        ServiceInstance first = createService();

        ServiceInstance replacement =
                new ServiceInstance(
                        "payment-1",
                        "payment",
                        "localhost",
                        8082
                );

        registry.register(first);
        registry.register(replacement);

        assertEquals(1, registry.size());

        assertSame(
                replacement,
                registry.findById("payment-1")
        );

        assertEquals(2, eventStore.size());

        assertEquals(
                "true",
                latestEvent().metadata().get("replaced")
        );

        assertEquals(
                "8082",
                latestEvent().metadata().get("port")
        );
    }

    @Test
    void shouldPublishServiceDeregistrationEvent() {

        ServiceInstance service = createService();

        registry.register(service);

        ServiceInstance removed =
                registry.deregister("payment-1");

        assertSame(service, removed);

        assertNull(registry.findById("payment-1"));

        assertEquals(0, registry.size());

        assertEquals(2, eventStore.size());

        assertEquals(
                PhoenixEventType.SERVICE_DEREGISTERED,
                latestEvent().type()
        );

        assertEquals(
                "payment-1",
                latestEvent().serviceId()
        );
    }

    @Test
    void shouldNotPublishUnknownServiceDeregistration() {

        assertNull(registry.deregister("unknown"));

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldNotPublishDuplicateDeregistration() {

        registry.register(createService());

        registry.deregister("payment-1");

        registry.deregister("payment-1");

        assertEquals(2, eventStore.size());
    }

    @Test
    void shouldPublishAfterRegistrationIsVisible() {

        publisher.subscribe(event -> {

            assertNotNull(
                    registry.findById(event.serviceId())
            );
        });

        registry.register(createService());
    }

    @Test
    void shouldPublishAfterDeregistrationIsVisible() {

        registry.register(createService());

        publisher.subscribe(event -> {

            assertNull(
                    registry.findById(event.serviceId())
            );
        });

        registry.deregister("payment-1");
    }

    @Test
    void shouldContinueRegistrationAfterListenerFailure() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Listener failure"
            );
        });

        assertDoesNotThrow(
                () -> registry.register(createService())
        );

        assertEquals(1, registry.size());

        assertEquals(1, eventStore.size());

        assertEquals(
                1L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldPreserveOriginalConstructor() {

        ServiceRegistry originalRegistry =
                new ServiceRegistry();

        originalRegistry.register(createService());

        assertEquals(1, originalRegistry.size());

        assertNotNull(
                originalRegistry.deregister("payment-1")
        );

        assertEquals(0, originalRegistry.size());

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldRejectNullPublisher() {

        assertThrows(
                NullPointerException.class,
                () -> new ServiceRegistry(null)
        );
    }

    @Test
    void shouldRejectNullServiceWithoutPublishing() {

        assertThrows(
                NullPointerException.class,
                () -> registry.register(null)
        );

        assertEquals(0, eventStore.size());

        assertEquals(0, registry.size());
    }
}
