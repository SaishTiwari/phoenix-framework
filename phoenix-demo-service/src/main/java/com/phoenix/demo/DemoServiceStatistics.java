
package com.phoenix.demo;

public record DemoServiceStatistics(
        long totalRequests,
        long successfulRequests,
        long failedRequests,
        long healthCheckRequests,
        long uptimeMillis) {

    public double successRate() {

        if (totalRequests == 0) {

            return 0.0;
        }

        return (double) successfulRequests
                / totalRequests;
    }

    public double failureRate() {

        if (totalRequests == 0) {

            return 0.0;
        }

        return (double) failedRequests
                / totalRequests;
    }
}
