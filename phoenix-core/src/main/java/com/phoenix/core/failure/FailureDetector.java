package com.phoenix.core.failure;

import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.registry.ServiceRegistry;

public class FailureDetector {

    private final ServiceRegistry serviceRegistry;
    private final HeartbeatMonitor heartbeatMonitor;

    public FailureDetector(ServiceRegistry serviceRegistry,
                           HeartbeatMonitor heartbeatMonitor) {
        this.serviceRegistry = serviceRegistry;
        this.heartbeatMonitor = heartbeatMonitor;
    }

    public FailureEvent detectHeartbeatFailure(String serviceId) {

        if (serviceRegistry.findById(serviceId) == null) {
            return null;
        }

        if (!heartbeatMonitor.hasTimedOut(serviceId)) {
            return null;
        }

        return new FailureEvent(
                serviceId,
                FailureType.TIMEOUT,
                "Heartbeat timeout exceeded"
        );
    }
}