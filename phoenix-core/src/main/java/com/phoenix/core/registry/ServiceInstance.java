package com.phoenix.core.registry;

public class ServiceInstance {

    private final String serviceId;
    private final String serviceName;
    private final String host;
    private final int port;

    private volatile ServiceStatus status;

    private volatile long lastHeartbeat;  //volatile ensures that changes to lastHeartbeat are visible across threads rather than one thread potentially reading an outdated value.

    public ServiceInstance(String serviceId,
                           String serviceName,
                           String host,
                           int port) {

        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.host = host;
        this.port = port;
        this.status = ServiceStatus.UNKNOWN;
        this.lastHeartbeat = 0;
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
    public long getLastHeartbeat() {
        return lastHeartbeat;
    }

    public void updateHeartbeat() {
        this.lastHeartbeat = System.currentTimeMillis();
    }
}