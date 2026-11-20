
package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

public class ActiveHealthChecker {

    private final ServiceRegistry serviceRegistry;
    private final HealthProbe healthProbe;

    public ActiveHealthChecker(ServiceRegistry serviceRegistry,
                               HealthProbe healthProbe) {
        this.serviceRegistry = serviceRegistry;
        this.healthProbe = healthProbe;
    }

    public boolean checkHealth(String serviceId) {

        ServiceInstance service = serviceRegistry.findById(serviceId);

        if (service == null) {
            return false;
        }

        boolean healthy = healthProbe.isHealthy(service);

        if (service.getStatus() != ServiceStatus.ISOLATED) {
            service.setStatus(
                    healthy
                            ? ServiceStatus.HEALTHY
                            : ServiceStatus.UNHEALTHY
            );
        }

        return healthy;
    }
}
