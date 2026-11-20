
package com.phoenix.core.failure;

import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.registry.ServiceRegistry;

public class FailureDetector {

    private final ServiceRegistry serviceRegistry;
    private final HeartbeatMonitor heartbeatMonitor;
    private final FailureClassifier failureClassifier;

    public FailureDetector(ServiceRegistry serviceRegistry,
                           HeartbeatMonitor heartbeatMonitor) {
        this.serviceRegistry = serviceRegistry;
        this.heartbeatMonitor = heartbeatMonitor;
        this.failureClassifier = new FailureClassifier();
    }

    public FailureEvent detectHeartbeatFailure(String serviceId) {

        if (serviceRegistry.findById(serviceId) == null) {
            return null;
        }

        if (!heartbeatMonitor.hasTimedOut(serviceId)) {
            return null;
        }

        FailureEvidence evidence = FailureEvidence.HEARTBEAT_TIMEOUT;
        FailureType failureType = failureClassifier.classify(evidence);

        return new FailureEvent(
                serviceId,
                failureType,
                "Heartbeat timeout exceeded"
        );
    }
}
