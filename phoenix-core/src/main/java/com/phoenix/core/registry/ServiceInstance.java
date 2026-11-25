
package com.phoenix.core.registry;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public class ServiceInstance {

    private final String serviceId;
    private final String serviceName;
    private final String host;
    private final int port;

    private final AtomicReference<ServiceStatus> status;

    private volatile long lastHeartbeat;

    public ServiceInstance(
            String serviceId,
            String serviceName,
            String host,
            int port) {

        this.serviceId = serviceId;
        this.serviceName = serviceName;
        this.host = host;
        this.port = port;

        this.status = new AtomicReference<>(ServiceStatus.UNKNOWN);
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
        return status.get();
    }

    public void setStatus(ServiceStatus newStatus) {

        status.set(
                Objects.requireNonNull(
                        newStatus,
                        "Service status must not be null"
                )
        );
    }

    public boolean compareAndSetStatus(
            ServiceStatus expectedStatus,
            ServiceStatus newStatus) {

        Objects.requireNonNull(
                expectedStatus,
                "Expected status must not be null"
        );

        Objects.requireNonNull(
                newStatus,
                "New status must not be null"
        );

        return status.compareAndSet(expectedStatus, newStatus);
    }

    public boolean updateHealthStatus(ServiceStatus newStatus) {

        Objects.requireNonNull(
                newStatus,
                "Health status must not be null"
        );

        if (newStatus != ServiceStatus.HEALTHY
                && newStatus != ServiceStatus.UNHEALTHY) {

            throw new IllegalArgumentException(
                    "Health status must be HEALTHY or UNHEALTHY"
            );
        }

        while (true) {

            ServiceStatus currentStatus = status.get();

            if (currentStatus == ServiceStatus.ISOLATED) {
                return false;
            }

            if (status.compareAndSet(currentStatus, newStatus)) {
                return true;
            }
        }
    }

    public long getLastHeartbeat() {
        return lastHeartbeat;
    }

    public void updateHeartbeat() {
        this.lastHeartbeat = System.currentTimeMillis();
    }
}
