
package com.phoenix.demo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FailureInjectorTest {

    private FailureInjector injector;

    @BeforeEach
    void setUp() {
        injector = new FailureInjector();
    }

    @Test
    void shouldInitiallyUseNormalMode() {
        assertEquals(FailureMode.NORMAL, injector.getMode());
        assertEquals(0, injector.getConfiguration().delayMillis());
    }

    @Test
    void shouldReturnHealthyResponseInNormalMode()
            throws InterruptedException {

        assertEquals(200, injector.evaluateHealthRequest());
    }

    @Test
    void shouldReturnSuccessfulApplicationResponseInNormalMode()
            throws InterruptedException {

        assertEquals(200, injector.evaluateApplicationRequest());
    }

    @Test
    void shouldReturnUnavailableHealthResponse()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE, 0
                )
        );

        assertEquals(503, injector.evaluateHealthRequest());
    }

    @Test
    void shouldReturnUnavailableApplicationResponse()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE, 0
                )
        );

        assertEquals(503, injector.evaluateApplicationRequest());
    }

    @Test
    void shouldSimulateApplicationError()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR, 0
                )
        );

        assertEquals(500, injector.evaluateApplicationRequest());
    }

    @Test
    void shouldKeepHealthHealthyDuringApplicationError()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.APPLICATION_ERROR, 0
                )
        );

        assertEquals(200, injector.evaluateHealthRequest());
    }

    @Test
    void shouldSimulateHealthLatency()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.LATENCY, 100
                )
        );

        long start = System.nanoTime();

        assertEquals(200, injector.evaluateHealthRequest());

        long elapsed = System.nanoTime() - start;

        assertTrue(elapsed >= 100_000_000L);
    }

    @Test
    void shouldSimulateApplicationLatency()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.LATENCY, 100
                )
        );

        long start = System.nanoTime();

        assertEquals(200, injector.evaluateApplicationRequest());

        long elapsed = System.nanoTime() - start;

        assertTrue(elapsed >= 100_000_000L);
    }

    @Test
    void shouldResetToNormalMode()
            throws InterruptedException {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.UNAVAILABLE, 0
                )
        );

        injector.reset();

        assertEquals(FailureMode.NORMAL, injector.getMode());
        assertEquals(0, injector.getConfiguration().delayMillis());
        assertEquals(200, injector.evaluateHealthRequest());
    }

    @Test
    void shouldRejectNegativeDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new FailureConfiguration(
                        FailureMode.LATENCY, -1
                )
        );
    }

    @Test
    void shouldRejectExcessiveDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new FailureConfiguration(
                        FailureMode.LATENCY, 30001
                )
        );
    }

    @Test
    void shouldRejectZeroLatencyDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new FailureConfiguration(
                        FailureMode.LATENCY, 0
                )
        );
    }

    @Test
    void shouldRejectDelayForNonLatencyMode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new FailureConfiguration(
                        FailureMode.NORMAL, 100
                )
        );
    }

    @Test
    void shouldRejectNullFailureMode() {

        assertThrows(
                NullPointerException.class,
                () -> new FailureConfiguration(null, 0)
        );
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> injector.configure(null)
        );
    }

    @Test
    void shouldPropagateInterruptedException() {

        injector.configure(
                new FailureConfiguration(
                        FailureMode.LATENCY, 1000
                )
        );

        Thread.currentThread().interrupt();

        try {

            assertThrows(
                    InterruptedException.class,
                    injector::evaluateHealthRequest
            );

        } finally {

            Thread.interrupted();
        }
    }
}
