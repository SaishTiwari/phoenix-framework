
package com.phoenix.core.registry;

public record ServiceInformation(
        String serviceId,
        String serviceName,
        String host,
        int port,
        ServiceStatus status,
        long lastHeartbeat,
        boolean managed,
        boolean processRunning) {
}
