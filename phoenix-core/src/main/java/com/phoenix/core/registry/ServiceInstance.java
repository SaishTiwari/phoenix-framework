package com.phoenix.core.registry;

public class ServiceInstance {

    private final String serviceId;
    private final String serviceName;
    private final String host;
    private final int port;

    private ServiceStatus status;

    public ServiceInstance(String serviceId,
                           String serviceName,
                           String host,
                           int port) {

        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.host = host;
        this.port = port;
        this.status = ServiceStatus.UNKNOWN;
    }

    public String getServiceId() {
        return serviceId;
    }

    public String getServiceName() {
        return serviceName;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public ServiceStatus getStatus() {
        return status;
    }

    public void setStatus(ServiceStatus status) {
        this.status = status;
    }
}