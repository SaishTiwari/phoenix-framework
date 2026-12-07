
package com.phoenix.core.monitoring;

public record MonitoringStatistics(
        long completedCycles,
        long processedServices,
        long detectedFailures,
        long processingErrors,
        long skippedCycles,
        boolean running,
        boolean cycleInProgress) {

    public double failureDetectionRate() {

        if (processedServices == 0) {

            return 0.0;
        }

        return (double) detectedFailures
                / processedServices;
    }

    public double processingErrorRate() {

        if (processedServices == 0) {

            return 0.0;
        }

        return (double) processingErrors
                / processedServices;
    }

    public double averageServicesPerCompletedCycle() {

        if (completedCycles == 0) {

            return 0.0;
        }

        return (double) processedServices
                / completedCycles;
    }
}
