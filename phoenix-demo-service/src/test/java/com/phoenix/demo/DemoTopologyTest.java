
package com.phoenix.demo;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoTopologyTest {

    @Test
    void shouldCreateStandardTopology() {

        DemoTopology topology = DemoTopology.standard();

        assertEquals(4, topology.size());
    }

    @Test
    void shouldContainTwoPaymentInstances() {

        assertEquals(
                2,
                DemoTopology.standard()
                        .findByName("payment")
                        .size()
        );
    }

    @Test
    void shouldFindServiceById() {

        DemoServiceDefinition service =
                DemoTopology.standard()
                        .findById("payment-1")
                        .orElseThrow();

        assertEquals(9001, service.port());
    }

    @Test
    void shouldReturnEmptyForUnknownService() {

        assertTrue(
                DemoTopology.standard()
                        .findById("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyForUnknownServiceName() {

        assertTrue(
                DemoTopology.standard()
                        .findByName("unknown")
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectDuplicateServiceIds() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoTopology(
                        List.of(
                                new DemoServiceDefinition(
                                        "payment-1",
                                        "payment",
                                        9001
                                ),
                                new DemoServiceDefinition(
                                        "payment-1",
                                        "payment",
                                        9002
                                )
                        )
                )
        );
    }

    @Test
    void shouldRejectDuplicatePorts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoTopology(
                        List.of(
                                new DemoServiceDefinition(
                                        "payment-1",
                                        "payment",
                                        9001
                                ),
                                new DemoServiceDefinition(
                                        "payment-2",
                                        "payment",
                                        9001
                                )
                        )
                )
        );
    }

    @Test
    void shouldRejectEmptyTopology() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoTopology(List.of())
        );
    }

    @Test
    void shouldRejectNullTopology() {

        assertThrows(
                NullPointerException.class,
                () -> new DemoTopology(null)
        );
    }

    @Test
    void shouldDefensivelyCopyServiceDefinitions() {

        List<DemoServiceDefinition> services =
                new ArrayList<>();

        services.add(
                new DemoServiceDefinition(
                        "payment-1",
                        "payment",
                        9001
                )
        );

        DemoTopology topology =
                new DemoTopology(services);

        services.clear();

        assertEquals(1, topology.size());
    }

    @Test
    void shouldExposeImmutableServiceDefinitions() {

        DemoTopology topology =
                DemoTopology.standard();

        assertThrows(
                UnsupportedOperationException.class,
                () -> topology.services().clear()
        );
    }

    @Test
    void shouldRejectInvalidServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoServiceDefinition(
                        "invalid service",
                        "payment",
                        9001
                )
        );
    }

    @Test
    void shouldRejectInvalidServiceName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoServiceDefinition(
                        "payment-1",
                        "",
                        9001
                )
        );
    }

    @Test
    void shouldRejectInvalidPort() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoServiceDefinition(
                        "payment-1",
                        "payment",
                        0
                )
        );
    }

    @Test
    void shouldRejectExcessivePort() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoServiceDefinition(
                        "payment-1",
                        "payment",
                        65536
                )
        );
    }

    @Test
    void shouldGenerateCorrectEndpointUris() {

        DemoServiceDefinition service =
                new DemoServiceDefinition(
                        "payment-1",
                        "payment",
                        9001
                );

        assertEquals(
                "http://127.0.0.1:9001",
                service.baseUri().toString()
        );

        assertEquals(
                "http://127.0.0.1:9001/health",
                service.healthUri().toString()
        );

        assertEquals(
                "http://127.0.0.1:9001/service",
                service.applicationUri().toString()
        );

        assertEquals(
                "http://127.0.0.1:9001/info",
                service.informationUri().toString()
        );

        assertEquals(
                "http://127.0.0.1:9001/metrics",
                service.metricsUri().toString()
        );

        assertEquals(
                "http://127.0.0.1:9001/failure",
                service.failureControlUri().toString()
        );
    }
}
