
package com.phoenix.demo;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(90)
class DemoScenarioRunnerTest {

    private static DemoScenarioRunner runner;

    @BeforeAll
    static void setUp() {

        Path configuration = Path.of(
                "config",
                "demo.properties"
        );

        assertTrue(
                Files.isRegularFile(configuration),
                "Demonstration configuration not found"
        );

        runner = new DemoScenarioRunner(configuration);
    }

    @Test
    void shouldCompleteBaselineScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.BASELINE);

        assertEquals(
                "4",
                result.measurements().get("registeredServices")
        );

        assertEquals(
                "4",
                result.measurements().get("successfulRequests")
        );
    }

    @Test
    void shouldCompleteCrashRecoveryScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.CRASH_RECOVERY);

        assertNotNull(
                result.measurements().get("originalPid")
        );

        assertNotNull(
                result.measurements().get("replacementPid")
        );

        assertNotEquals(
                result.measurements().get("originalPid"),
                result.measurements().get("replacementPid")
        );

        assertTrue(
                Long.parseLong(
                        result.measurements().get(
                                "successfulRecoveryAttempts"
                        )
                ) >= 1
        );
    }

    @Test
    void shouldCompleteNetworkReroutingScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.NETWORK_REROUTING);

        assertEquals(
                "payment-1",
                result.measurements().get("requestedService")
        );

        assertEquals(
                "payment-2",
                result.measurements().get("respondingService")
        );

        assertEquals(
                "200",
                result.measurements().get("httpStatus")
        );
    }

    @Test
    void shouldCompleteTimeoutIsolationScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.TIMEOUT_ISOLATION);

        assertEquals(
                "ISOLATED",
                result.measurements().get("finalStatus")
        );

        assertEquals(
                "true",
                result.measurements().get("processStillRunning")
        );
    }

    @Test
    void shouldCompleteRetryScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.RETRY);

        assertTrue(
                Long.parseLong(
                        result.measurements().get("retryEvents")
                ) > 0
        );

        assertEquals(
                "200",
                result.measurements().get("finalHttpStatus")
        );
    }

    @Test
    void shouldCompleteCircuitBreakerScenario() {

        DemoScenarioResult result =
                execute(DemoScenario.CIRCUIT_BREAKER);

        assertEquals(
                "OPEN",
                result.measurements().get("stateAfterFailures")
        );

        assertEquals(
                "true",
                result.measurements().get("requestRejected")
        );

        assertEquals(
                "CLOSED",
                result.measurements().get("finalState")
        );

        assertEquals(
                "200",
                result.measurements().get("finalHttpStatus")
        );
    }

    private DemoScenarioResult execute(
            DemoScenario scenario) {

        DemoScenarioResult result = runner.run(scenario);

        assertTrue(
                result.successful(),
                result.message()
        );

        assertEquals(scenario, result.scenario());

        assertFalse(result.duration().isNegative());

        assertNotNull(result.startedAt());

        assertFalse(result.measurements().isEmpty());

        return result;
    }
}
