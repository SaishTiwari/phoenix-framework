
package com.phoenix.demo;

import com.phoenix.core.PhoenixFramework;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class DemoDiagnosticsTest {

    private PhoenixFramework framework;

    private ByteArrayOutputStream buffer;

    private PrintStream output;

    private DemoDiagnostics diagnostics;

    @BeforeEach
    void setUp() {

        framework = new PhoenixFramework();

        buffer = new ByteArrayOutputStream();

        output = new PrintStream(
                buffer,
                true,
                StandardCharsets.UTF_8
        );

        diagnostics = new DemoDiagnostics(
                framework,
                output
        );
    }

    @AfterEach
    void tearDown() {

        try {

            framework.close();

        } finally {

            output.close();
        }
    }

    @Test
    void shouldPrintCompleteDiagnosticSnapshot() {

        diagnostics.printSnapshot();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("PHOENIX DIAGNOSTICS")
                ),

                () -> assertTrue(
                        result.contains("Timestamp:")
                ),

                () -> assertTrue(
                        result.contains("FRAMEWORK STATUS")
                ),

                () -> assertTrue(
                        result.contains("SERVICE STATUS")
                ),

                () -> assertTrue(
                        result.contains("MONITORING STATISTICS")
                ),

                () -> assertTrue(
                        result.contains("RECOVERY STATISTICS")
                ),

                () -> assertTrue(
                        result.contains("CIRCUIT BREAKER STATES")
                ),

                () -> assertTrue(
                        result.contains("RECENT EVENTS")
                )
        );
    }

    @Test
    void shouldPrintInitialFrameworkStatus() {

        diagnostics.printFrameworkStatus();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("Running: false")
                ),

                () -> assertTrue(
                        result.contains("Registered services: 0")
                ),

                () -> assertTrue(
                        result.contains("Active recoveries: 0")
                ),

                () -> assertTrue(
                        result.contains("Suppressed recoveries: 0")
                ),

                () -> assertTrue(
                        result.contains("Evicted events: 0")
                )
        );
    }

    @Test
    void shouldPrintRegisteredServiceCount() {

        registerPaymentService();

        diagnostics.printFrameworkStatus();

        assertTrue(
                capturedOutput().contains(
                        "Registered services: 1"
                )
        );
    }

    @Test
    void shouldPrintRegisteredServiceInformation() {

        registerPaymentService();

        diagnostics.printServiceStatus();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("payment-1")
                ),

                () -> assertTrue(
                        result.contains("payment")
                ),

                () -> assertTrue(
                        result.contains("9001")
                ),

                () -> assertTrue(
                        result.contains("UNKNOWN")
                )
        );
    }

    @Test
    void shouldPrintHealthyServiceAfterHeartbeat() {

        registerPaymentService();

        framework.recordHeartbeat("payment-1");

        diagnostics.printServiceStatus();

        assertTrue(
                capturedOutput().contains("HEALTHY")
        );
    }

    @Test
    void shouldPrintInitialMonitoringStatistics() {

        diagnostics.printMonitoringStatistics();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("Completed cycles: 0")
                ),

                () -> assertTrue(
                        result.contains("Processed services: 0")
                ),

                () -> assertTrue(
                        result.contains("Detected failures: 0")
                ),

                () -> assertTrue(
                        result.contains("Processing errors: 0")
                ),

                () -> assertTrue(
                        result.contains("Skipped cycles: 0")
                ),

                () -> assertTrue(
                        result.contains("Cycle in progress: false")
                ),

                () -> assertTrue(
                        result.contains(
                                "Average services per cycle: 0.00"
                        )
                )
        );
    }

    @Test
    void shouldPrintInitialRecoveryStatistics() {

        registerPaymentService();

        diagnostics.printRecoveryStatistics();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("Service: payment-1")
                ),

                () -> assertTrue(
                        result.contains("Total attempts: 0")
                ),

                () -> assertTrue(
                        result.contains("Successful attempts: 0")
                ),

                () -> assertTrue(
                        result.contains("Failed attempts: 0")
                ),

                () -> assertTrue(
                        result.contains("Pending verification: 0")
                ),

                () -> assertTrue(
                        result.contains("Cooldown rejections: 0")
                ),

                () -> assertTrue(
                        result.contains("Duplicate rejections: 0")
                ),

                () -> assertTrue(
                        result.contains("Recovery in progress: false")
                ),

                () -> assertTrue(
                        result.contains("Recovery cooldown: false")
                ),

                () -> assertTrue(
                        result.contains("Recovery success rate: N/A")
                )
        );
    }

    @Test
    void shouldPrintUninitializedCircuitBreaker() {

        registerPaymentService();

        diagnostics.printCircuitBreakerStates();

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains("payment-1")
                ),

                () -> assertTrue(
                        result.contains("NOT_INITIALIZED")
                ),

                () -> assertTrue(
                        result.contains("Consecutive failures: 0")
                )
        );
    }

    @Test
    void shouldPrintInitializedCircuitBreaker()
            throws Exception {

        registerPaymentService();

        framework.executeResilient(
                "payment-1",
                () -> "SUCCESS",
                exception -> false,
                exception -> false
        );

        diagnostics.printCircuitBreakerStates();

        String result = capturedOutput();

        assertTrue(result.contains("CLOSED"));

        assertFalse(
                result.contains("NOT_INITIALIZED")
        );
    }

    @Test
    void shouldPrintRecentRegistrationEvent() {

        registerPaymentService();

        diagnostics.printRecentEvents(1);

        String result = capturedOutput();

        assertTrue(
                result.contains("RECENT EVENTS")
        );

        assertTrue(
                result.contains("[SERVICE_REGISTERED]")
        );

        assertTrue(
                result.contains("[payment-1]")
        );
    }

    @Test
    void shouldRespectRecentEventLimit() {

        registerPaymentService();

        framework.registerService(
                "inventory-1",
                "inventory",
                "127.0.0.1",
                9003
        );

        diagnostics.printRecentEvents(1);

        String result = capturedOutput();

        assertTrue(
                result.contains("[inventory-1]")
        );

        assertFalse(
                result.contains("[payment-1]")
        );
    }

    @Test
    void shouldRejectInvalidRecentEventLimits() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> diagnostics.printRecentEvents(0)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> diagnostics.printRecentEvents(-1)
                )
        );
    }

    @Test
    void shouldPrintServiceSpecificTimeline() {

        registerPaymentService();

        framework.registerService(
                "inventory-1",
                "inventory",
                "127.0.0.1",
                9003
        );

        framework.recordHeartbeat("payment-1");

        diagnostics.printServiceTimeline("payment-1");

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains(
                                "SERVICE TIMELINE: payment-1"
                        )
                ),

                () -> assertTrue(
                        result.contains("[SERVICE_REGISTERED]")
                ),

                () -> assertTrue(
                        result.contains("[HEARTBEAT_RECEIVED]")
                ),

                () -> assertFalse(
                        result.contains("[inventory-1]")
                )
        );
    }

    @Test
    void shouldPrintEmptyServiceTimelineMessage() {

        diagnostics.printServiceTimeline("missing-service");

        assertTrue(
                capturedOutput().contains(
                        "No events recorded for service: missing-service"
                )
        );
    }

    @Test
    void shouldExcludeNonRecoveryEventsFromRecoveryTimeline() {

        registerPaymentService();

        framework.recordHeartbeat("payment-1");

        diagnostics.printRecoveryTimeline("payment-1");

        String result = capturedOutput();

        assertAll(
                () -> assertTrue(
                        result.contains(
                                "RECOVERY TIMELINE: payment-1"
                        )
                ),

                () -> assertTrue(
                        result.contains(
                                "No recovery events recorded for service: payment-1"
                        )
                ),

                () -> assertFalse(
                        result.contains("[SERVICE_REGISTERED]")
                ),

                () -> assertFalse(
                        result.contains("[HEARTBEAT_RECEIVED]")
                )
        );
    }

    @Test
    void shouldPrintEmptyRecoveryOperationTimeline() {

        diagnostics.printRecoveryOperationTimeline(
                "missing-recovery-id"
        );

        assertTrue(
                capturedOutput().contains(
                        "No events recorded for recovery operation: missing-recovery-id"
                )
        );
    }

    @Test
    void shouldRejectNullTimelineIdentifiers() {

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> diagnostics.printServiceTimeline(null)
                ),

                () -> assertThrows(
                        NullPointerException.class,
                        () -> diagnostics.printRecoveryTimeline(null)
                ),

                () -> assertThrows(
                        NullPointerException.class,
                        () -> diagnostics.printRecoveryOperationTimeline(null)
                )
        );
    }

    @Test
    void shouldRejectBlankTimelineIdentifiers() {

        assertAll(
                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> diagnostics.printServiceTimeline(" ")
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> diagnostics.printRecoveryTimeline("")
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> diagnostics.printRecoveryOperationTimeline(" ")
                )
        );
    }

    @Test
    void shouldRejectNullConstructorDependencies() {

        assertAll(
                () -> assertThrows(
                        NullPointerException.class,
                        () -> new DemoDiagnostics(null)
                ),

                () -> assertThrows(
                        NullPointerException.class,
                        () -> new DemoDiagnostics(
                                framework,
                                null
                        )
                )
        );
    }

    @Test
    void shouldPrintDiagnosticsAfterFrameworkShutdown() {

        registerPaymentService();

        framework.close();

        assertDoesNotThrow(
                diagnostics::printSnapshot
        );

        String result = capturedOutput();

        assertTrue(
                result.contains("Running: false")
        );

        assertTrue(
                result.contains("payment-1")
        );
    }

    private void registerPaymentService() {

        assertTrue(
                framework.registerService(
                        "payment-1",
                        "payment",
                        "127.0.0.1",
                        9001
                )
        );
    }

    private String capturedOutput() {

        output.flush();

        return buffer.toString(
                StandardCharsets.UTF_8
        );
    }
}
