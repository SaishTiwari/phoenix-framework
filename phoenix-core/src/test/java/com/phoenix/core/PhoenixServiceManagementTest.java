
package com.phoenix.core;

import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.process.ProcessConfiguration;
import com.phoenix.core.registry.ServiceInformation;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PhoenixServiceManagementTest {

    private PhoenixFramework phoenix;

    @BeforeEach
    void setUp() {

        phoenix = new PhoenixFramework();
    }

    @AfterEach
    void tearDown() {

        phoenix.close();
    }

    private boolean register(String serviceId) {

        return phoenix.registerService(
                serviceId,
                "payment",
                "localhost",
                8081
        );
    }

    private ProcessConfiguration processConfiguration() {

        return new ProcessConfiguration(
                List.of("java", "-version"),
                Path.of(".")
        );
    }

    private boolean registerManaged(String serviceId) {

        return phoenix.registerManagedService(
                serviceId,
                "payment",
                "localhost",
                8081,
                processConfiguration()
        );
    }

    @Test
    void shouldRegisterExternalService() {

        assertTrue(register("payment-1"));

        assertEquals(
                1,
                phoenix.getRegisteredServiceCount()
        );
    }

    @Test
    void shouldRejectDuplicateServiceRegistration() {

        assertTrue(register("payment-1"));

        assertFalse(register("payment-1"));

        assertEquals(
                1,
                phoenix.getRegisteredServiceCount()
        );
    }

    @Test
    void shouldInitiallyReportUnknownStatus() {

        register("payment-1");

        assertEquals(
                ServiceStatus.UNKNOWN,
                phoenix.getServiceStatus("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldReturnEmptyStatusForUnknownService() {

        assertTrue(
                phoenix.getServiceStatus("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnServiceInformation() {

        register("payment-1");

        ServiceInformation information =
                phoenix.getServiceInformation("payment-1")
                        .orElseThrow();

        assertEquals(
                "payment-1",
                information.serviceId()
        );

        assertEquals(
                "payment",
                information.serviceName()
        );

        assertEquals(
                "localhost",
                information.host()
        );

        assertEquals(8081, information.port());

        assertFalse(information.managed());

        assertFalse(information.processRunning());
    }

    @Test
    void shouldReturnEmptyInformationForUnknownService() {

        assertTrue(
                phoenix.getServiceInformation("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnRegisteredServicesInStableOrder() {

        register("payment-3");

        register("payment-1");

        register("payment-2");

        List<String> ids =
                phoenix.getRegisteredServices()
                        .stream()
                        .map(ServiceInformation::serviceId)
                        .toList();

        assertEquals(
                List.of(
                        "payment-1",
                        "payment-2",
                        "payment-3"
                ),
                ids
        );
    }

    @Test
    void shouldReturnImmutableServiceCollection() {

        register("payment-1");

        assertThrows(
                UnsupportedOperationException.class,
                () -> phoenix.getRegisteredServices()
                        .clear()
        );
    }

    @Test
    void shouldReturnIndependentServiceSnapshot() {

        register("payment-1");

        ServiceInformation original =
                phoenix.getServiceInformation("payment-1")
                        .orElseThrow();

        phoenix.recordHeartbeat("payment-1");

        assertEquals(
                ServiceStatus.UNKNOWN,
                original.status()
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                phoenix.getServiceStatus("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldRecordHeartbeatThroughPublicApi() {

        register("payment-1");

        assertTrue(
                phoenix.recordHeartbeat("payment-1")
        );

        assertEquals(
                ServiceStatus.HEALTHY,
                phoenix.getServiceStatus("payment-1")
                        .orElseThrow()
        );

        assertTrue(
                phoenix.getServiceInformation("payment-1")
                        .orElseThrow()
                        .lastHeartbeat() > 0
        );
    }

    @Test
    void shouldRejectHeartbeatForUnknownService() {

        assertFalse(
                phoenix.recordHeartbeat("unknown")
        );
    }

    @Test
    void shouldDeregisterExternalService() {

        register("payment-1");

        assertTrue(
                phoenix.deregisterService("payment-1")
        );

        assertEquals(
                0,
                phoenix.getRegisteredServiceCount()
        );

        assertTrue(
                phoenix.getServiceInformation("payment-1")
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectUnknownServiceDeregistration() {

        assertFalse(
                phoenix.deregisterService("unknown")
        );
    }

    @Test
    void shouldRegisterManagedService() {

        assertTrue(registerManaged("payment-1"));

        ServiceInformation information =
                phoenix.getServiceInformation("payment-1")
                        .orElseThrow();

        assertTrue(information.managed());

        assertFalse(information.processRunning());

        assertEquals(
                ServiceStatus.ISOLATED,
                information.status()
        );
    }

    @Test
    void shouldRejectDuplicateManagedRegistration() {

        assertTrue(registerManaged("payment-1"));

        assertFalse(registerManaged("payment-1"));
    }

    @Test
    void shouldRejectManagedRegistrationForExistingExternalService() {

        register("payment-1");

        assertFalse(registerManaged("payment-1"));
    }

    @Test
    void shouldRejectExternalRegistrationForExistingManagedService() {

        registerManaged("payment-1");

        assertFalse(register("payment-1"));
    }

    @Test
    void shouldDeregisterUnstartedManagedService() {

        registerManaged("payment-1");

        assertTrue(
                phoenix.deregisterService("payment-1")
        );

        assertEquals(
                0,
                phoenix.getRegisteredServiceCount()
        );
    }

    @Test
    void shouldAllowRegistrationAfterManagedDeregistration() {

        registerManaged("payment-1");

        assertTrue(
                phoenix.deregisterService("payment-1")
        );

        assertTrue(registerManaged("payment-1"));
    }

    @Test
    void shouldRejectStartForUnmanagedService() {

        register("payment-1");

        assertFalse(
                phoenix.startManagedService("payment-1")
        );
    }

    @Test
    void shouldRejectStopForUnmanagedService() {

        register("payment-1");

        assertFalse(
                phoenix.stopManagedService("payment-1")
        );
    }

    @Test
    void shouldRejectStartAndStopForUnknownService() {

        assertFalse(
                phoenix.startManagedService("unknown")
        );

        assertFalse(
                phoenix.stopManagedService("unknown")
        );
    }

    @Test
    void shouldSupportStoppingUnstartedManagedService() {

        registerManaged("payment-1");

        assertTrue(
                phoenix.stopManagedService("payment-1")
        );

        assertEquals(
                ServiceStatus.ISOLATED,
                phoenix.getServiceStatus("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldPreserveIsolationWhenHeartbeatArrives() {

        registerManaged("payment-1");

        phoenix.recordHeartbeat("payment-1");

        assertEquals(
                ServiceStatus.ISOLATED,
                phoenix.getServiceStatus("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldPublishServiceRegistrationEvent() {

        register("payment-1");

        assertEquals(
                1,
                phoenix.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.SERVICE_REGISTERED
                        )
                        .size()
        );
    }

    @Test
    void shouldPublishServiceDeregistrationEvent() {

        register("payment-1");

        phoenix.deregisterService("payment-1");

        assertEquals(
                1,
                phoenix.getEventTimeline()
                        .getEventsByType(
                                PhoenixEventType.SERVICE_DEREGISTERED
                        )
                        .size()
        );
    }

    @Test
    void shouldRejectInvalidServiceIds() {

        assertThrows(
                NullPointerException.class,
                () -> register(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> register(" ")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> register("phoenix-framework")
        );
    }

    @Test
    void shouldRejectInvalidServiceNames() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        null,
                        "localhost",
                        8081
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        " ",
                        "localhost",
                        8081
                )
        );
    }

    @Test
    void shouldRejectInvalidHosts() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        "payment",
                        null,
                        8081
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        "payment",
                        " ",
                        8081
                )
        );
    }

    @Test
    void shouldRejectInvalidPorts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        "payment",
                        "localhost",
                        0
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> phoenix.registerService(
                        "payment-1",
                        "payment",
                        "localhost",
                        65536
                )
        );
    }

    @Test
    void shouldRejectNullProcessConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> phoenix.registerManagedService(
                        "payment-1",
                        "payment",
                        "localhost",
                        8081,
                        null
                )
        );

        assertEquals(
                0,
                phoenix.getRegisteredServiceCount()
        );
    }

    @Test
    void shouldRejectMutationsAfterFrameworkCloses() {

        register("payment-1");

        phoenix.close();

        assertThrows(
                IllegalStateException.class,
                () -> register("payment-2")
        );

        assertThrows(
                IllegalStateException.class,
                () -> registerManaged("payment-2")
        );

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.recordHeartbeat("payment-1")
        );

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.deregisterService("payment-1")
        );

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.startManagedService("payment-1")
        );

        assertThrows(
                IllegalStateException.class,
                () -> phoenix.stopManagedService("payment-1")
        );
    }

    @Test
    void shouldAllowDiagnosticReadsAfterClose() {

        register("payment-1");

        phoenix.close();

        assertEquals(
                1,
                phoenix.getRegisteredServiceCount()
        );

        assertTrue(
                phoenix.getServiceInformation("payment-1")
                        .isPresent()
        );
    }

    @Test
    void shouldMaintainIndependentServiceRegistries() {

        register("payment-1");

        try (PhoenixFramework second =
                     new PhoenixFramework()) {

            assertEquals(
                    0,
                    second.getRegisteredServiceCount()
            );

            assertTrue(
                    second.getServiceInformation("payment-1")
                            .isEmpty()
            );
        }
    }
}
