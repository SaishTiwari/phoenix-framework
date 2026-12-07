
package com.phoenix.core.monitoring;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MonitoringStatisticsTest {

    @Test
    void shouldExposeMonitoringCounters() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        10, 50, 5, 2, 1,
                        true, false
                );

        assertEquals(10, statistics.completedCycles());
        assertEquals(50, statistics.processedServices());
        assertEquals(5, statistics.detectedFailures());
        assertEquals(2, statistics.processingErrors());
        assertEquals(1, statistics.skippedCycles());

        assertTrue(statistics.running());

        assertFalse(statistics.cycleInProgress());
    }

    @Test
    void shouldCalculateFailureDetectionRate() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        10, 100, 25, 0, 0,
                        true, false
                );

        assertEquals(
                0.25,
                statistics.failureDetectionRate(),
                0.0001
        );
    }

    @Test
    void shouldCalculateProcessingErrorRate() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        10, 100, 0, 5, 0,
                        true, false
                );

        assertEquals(
                0.05,
                statistics.processingErrorRate(),
                0.0001
        );
    }

    @Test
    void shouldCalculateAverageServicesPerCycle() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        10, 50, 0, 0, 0,
                        true, false
                );

        assertEquals(
                5.0,
                statistics.averageServicesPerCompletedCycle(),
                0.0001
        );
    }

    @Test
    void shouldReturnZeroFailureRateWithoutServices() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        0, 0, 0, 0, 0,
                        false, false
                );

        assertEquals(
                0.0,
                statistics.failureDetectionRate()
        );
    }

    @Test
    void shouldReturnZeroErrorRateWithoutServices() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        0, 0, 0, 0, 0,
                        false, false
                );

        assertEquals(
                0.0,
                statistics.processingErrorRate()
        );
    }

    @Test
    void shouldReturnZeroAverageWithoutCompletedCycles() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        0, 5, 0, 0, 0,
                        true, true
                );

        assertEquals(
                0.0,
                statistics.averageServicesPerCompletedCycle()
        );
    }

    @Test
    void shouldSupportFractionalAverage() {

        MonitoringStatistics statistics =
                new MonitoringStatistics(
                        4, 10, 0, 0, 0,
                        true, false
                );

        assertEquals(
                2.5,
                statistics.averageServicesPerCompletedCycle()
        );
    }
}
