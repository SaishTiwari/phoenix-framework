
package com.phoenix.demo;

public enum DemoScenario {

    BASELINE(
            "Healthy distributed system"
    ),

    CRASH_RECOVERY(
            "Automatic recovery of a terminated JVM"
    ),

    NETWORK_REROUTING(
            "Alternative service routing during unavailability"
    ),

    TIMEOUT_ISOLATION(
            "Service isolation after heartbeat timeout"
    ),

    RETRY(
            "Retry execution with exponential backoff"
    ),

    CIRCUIT_BREAKER(
            "Circuit breaker protection and recovery"
    );

    private final String description;

    DemoScenario(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
