package com.phoenix.core.registry;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ServiceRegistry {

    private final Map<String, ServiceInstance> services =
            new ConcurrentHashMap<>();

    public void register(ServiceInstance service) {
        services.put(service.getServiceId(), service);
    }

    public ServiceInstance findById(String serviceId) {
        return services.get(serviceId);
    }

    public Collection<ServiceInstance> getAllServices() {
        return Collections.unmodifiableCollection(services.values());
    }

    public ServiceInstance deregister(String serviceId) {
        return services.remove(serviceId);
    }

    public int size() {
        return services.size();
    }
}