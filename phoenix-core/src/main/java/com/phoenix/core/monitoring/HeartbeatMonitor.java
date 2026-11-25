package com.phoenix.core.monitoring;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

public class HeartbeatMonitor {

    private final ServiceRegistry serviceRegistry;
    private final long heartbeatTimeoutMillis;



    public HeartbeatMonitor(ServiceRegistry serviceRegistry,
                            long heartbeatTimeoutMillis) {

        if (heartbeatTimeoutMillis <= 0) {
            throw new IllegalArgumentException(
                    "Heartbeat timeout must be greater than zero"
            );
        }

        this.serviceRegistry = serviceRegistry;
        this.heartbeatTimeoutMillis = heartbeatTimeoutMillis;
    }



    public boolean recordHeartbeat(String serviceId) { //That gives us observable behaviour we can test.

        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return false;
        }

        service.updateHeartbeat();
        service.updateHealthStatus(ServiceStatus.HEALTHY);
        return true;
    }

    public boolean hasTimedOut(String serviceId) {

        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return false;
        }

        long lastHeartbeat = service.getLastHeartbeat();

        if (lastHeartbeat == 0) {
            return false;
        }

        long elapsedTime =
                System.currentTimeMillis() - lastHeartbeat;

        return elapsedTime > heartbeatTimeoutMillis;
    }

    public boolean checkServiceHealth(String serviceId) {

        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return false;
        }

        if (hasTimedOut(serviceId)) {
            service.updateHealthStatus(ServiceStatus.UNHEALTHY);
            return false;
        }

        return service.getStatus() == ServiceStatus.HEALTHY;
    }

}