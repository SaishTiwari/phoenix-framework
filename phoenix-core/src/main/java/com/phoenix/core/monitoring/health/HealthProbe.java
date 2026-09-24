package com.phoenix.core.monitoring.health;

import com.phoenix.core.registry.ServiceInstance;

public interface HealthProbe {

    boolean isHealthy(ServiceInstance service);
}