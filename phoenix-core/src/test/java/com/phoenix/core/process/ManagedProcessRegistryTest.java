
package com.phoenix.core.process;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ManagedProcessRegistryTest {

    private final ManagedProcessRegistry registry =
            new ManagedProcessRegistry();

    private final ProcessConfiguration configuration =
            new ProcessConfiguration(
                    List.of("java", "-version"),
                    Path.of(".")
            );

    @Test
    void shouldRegisterManagedProcess() {

        assertTrue(
                registry.register("payment-1", configuration)
        );

        assertEquals(1, registry.size());
        assertTrue(registry.contains("payment-1"));
    }

    @Test
    void shouldRetrieveRegisteredProcess() {

        registry.register("payment-1", configuration);

        ManagedProcess managedProcess =
                registry.findById("payment-1")
                        .orElseThrow();

        assertEquals(
                "payment-1",
                managedProcess.getServiceId()
        );

        assertSame(
                configuration,
                managedProcess.getConfiguration()
        );
    }

    @Test
    void shouldRejectDuplicateRegistration() {

        assertTrue(
                registry.register("payment-1", configuration)
        );

        assertFalse(
                registry.register("payment-1", configuration)
        );

        assertEquals(1, registry.size());
    }

    @Test
    void shouldPreserveOriginalConfiguration() {

        registry.register("payment-1", configuration);

        ManagedProcess original =
                registry.findById("payment-1")
                        .orElseThrow();

        ProcessConfiguration replacement =
                new ProcessConfiguration(
                        List.of("java", "-help"),
                        Path.of(".")
                );

        assertFalse(
                registry.register("payment-1", replacement)
        );

        ManagedProcess current =
                registry.findById("payment-1")
                        .orElseThrow();

        assertSame(original, current);

        assertSame(
                configuration,
                current.getConfiguration()
        );
    }

    @Test
    void shouldRegisterMultipleProcesses() {

        assertTrue(
                registry.register("payment-1", configuration)
        );

        assertTrue(
                registry.register("payment-2", configuration)
        );

        assertTrue(
                registry.register("order-1", configuration)
        );

        assertEquals(3, registry.size());
    }

    @Test
    void shouldReturnEmptyForUnknownProcess() {

        assertTrue(
                registry.findById("missing-service")
                        .isEmpty()
        );
    }

    @Test
    void shouldReturnFalseForUnknownProcess() {

        assertFalse(
                registry.contains("missing-service")
        );
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> registry.register(null, configuration)
        );

        assertThrows(
                NullPointerException.class,
                () -> registry.findById(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> registry.contains(null)
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> registry.register("   ", configuration)
        );

        assertEquals(0, registry.size());
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> registry.register("payment-1", null)
        );

        assertEquals(0, registry.size());
    }

    @Test
    void shouldAllowOnlyOneConcurrentRegistration()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<Boolean> first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out"
                    );
                }

                return registry.register(
                        "payment-1",
                        configuration
                );
            });

            Future<Boolean> second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Start signal timed out"
                    );
                }

                return registry.register(
                        "payment-1",
                        configuration
                );
            });

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS)
            );

            start.countDown();

            boolean firstResult =
                    first.get(5, TimeUnit.SECONDS);

            boolean secondResult =
                    second.get(5, TimeUnit.SECONDS);

            assertNotEquals(firstResult, secondResult);

            assertEquals(1, registry.size());

            assertTrue(registry.contains("payment-1"));

        } finally {

            start.countDown();
            executor.shutdownNow();
        }
    }
}
