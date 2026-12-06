
package com.phoenix.core.resilience.circuitbreaker;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBreakerRegistryTest {

    private final CircuitBreakerConfiguration configuration =
            new CircuitBreakerConfiguration(
                    3,
                    Duration.ofSeconds(10)
            );

    private final CircuitBreakerRegistry registry =
            new CircuitBreakerRegistry(configuration);

    @Test
    void shouldCreateCircuitBreaker() {

        CircuitBreaker breaker =
                registry.getOrCreate("payment-1");

        assertNotNull(breaker);

        assertEquals(
                CircuitBreakerState.CLOSED,
                breaker.getState()
        );

        assertEquals(1, registry.size());
    }

    @Test
    void shouldReturnExistingCircuitBreaker() {

        CircuitBreaker first =
                registry.getOrCreate("payment-1");

        CircuitBreaker second =
                registry.getOrCreate("payment-1");

        assertSame(first, second);

        assertEquals(1, registry.size());
    }

    @Test
    void shouldUseDefaultConfiguration() {

        CircuitBreaker breaker =
                registry.getOrCreate("payment-1");

        assertSame(
                configuration,
                breaker.getConfiguration()
        );
    }

    @Test
    void shouldRegisterCustomConfiguration() {

        CircuitBreakerConfiguration customConfiguration =
                new CircuitBreakerConfiguration(
                        5,
                        Duration.ofSeconds(20)
                );

        assertTrue(
                registry.register(
                        "payment-1",
                        customConfiguration
                )
        );

        CircuitBreaker breaker =
                registry.getOrCreate("payment-1");

        assertSame(
                customConfiguration,
                breaker.getConfiguration()
        );
    }

    @Test
    void shouldRejectDuplicateRegistration() {

        assertTrue(
                registry.register(
                        "payment-1",
                        configuration
                )
        );

        assertFalse(
                registry.register(
                        "payment-1",
                        configuration
                )
        );

        assertEquals(1, registry.size());
    }

    @Test
    void shouldPreserveExistingCircuitBreakerState() {

        CircuitBreaker original =
                registry.getOrCreate("payment-1");

        for (int i = 0; i < 3; i++) {

            original.recordFailure(
                    original.tryAcquirePermission()
                            .orElseThrow()
            );
        }

        CircuitBreakerConfiguration replacement =
                new CircuitBreakerConfiguration(
                        10,
                        Duration.ofSeconds(30)
                );

        assertFalse(
                registry.register(
                        "payment-1",
                        replacement
                )
        );

        CircuitBreaker current =
                registry.getOrCreate("payment-1");

        assertSame(original, current);

        assertEquals(
                CircuitBreakerState.OPEN,
                current.getState()
        );

        assertSame(
                configuration,
                current.getConfiguration()
        );
    }

    @Test
    void shouldMaintainIndependentCircuitBreakerStates() {

        CircuitBreaker payment =
                registry.getOrCreate("payment-1");

        CircuitBreaker order =
                registry.getOrCreate("order-1");

        for (int i = 0; i < 3; i++) {

            payment.recordFailure(
                    payment.tryAcquirePermission()
                            .orElseThrow()
            );
        }

        assertEquals(
                CircuitBreakerState.OPEN,
                payment.getState()
        );

        assertEquals(
                CircuitBreakerState.CLOSED,
                order.getState()
        );

        assertTrue(
                order.tryAcquirePermission().isPresent()
        );

        assertEquals(2, registry.size());
    }

    @Test
    void shouldFindRegisteredCircuitBreaker() {

        CircuitBreaker breaker =
                registry.getOrCreate("payment-1");

        assertSame(
                breaker,
                registry.findById("payment-1")
                        .orElseThrow()
        );

        assertTrue(
                registry.contains("payment-1")
        );
    }

    @Test
    void shouldNotCreateBreakerDuringLookup() {

        assertTrue(
                registry.findById("missing-service")
                        .isEmpty()
        );

        assertFalse(
                registry.contains("missing-service")
        );

        assertEquals(0, registry.size());
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> registry.getOrCreate(null)
        );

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
                () -> registry.getOrCreate("   ")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> registry.register("", configuration)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> registry.findById(" ")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> registry.contains(" ")
        );

        assertEquals(0, registry.size());
    }

    @Test
    void shouldRejectNullDefaultConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new CircuitBreakerRegistry(null)
        );
    }

    @Test
    void shouldRejectNullCustomConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> registry.register("payment-1", null)
        );

        assertEquals(0, registry.size());
    }

    @Test
    void shouldReturnSameBreakerDuringConcurrentCreation()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<CircuitBreaker> first =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Start signal timed out"
                            );
                        }

                        return registry.getOrCreate("payment-1");
                    });

            Future<CircuitBreaker> second =
                    executor.submit(() -> {

                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Start signal timed out"
                            );
                        }

                        return registry.getOrCreate("payment-1");
                    });

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS)
            );

            start.countDown();

            assertSame(
                    first.get(5, TimeUnit.SECONDS),
                    second.get(5, TimeUnit.SECONDS)
            );

            assertEquals(1, registry.size());

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            5,
                            TimeUnit.SECONDS
                    )
            );
        }
    }
}
