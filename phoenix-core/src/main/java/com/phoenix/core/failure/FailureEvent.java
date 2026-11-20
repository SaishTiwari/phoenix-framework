package com.phoenix.core.failure;

public class FailureEvent {

    private final String serviceId;
    private final FailureType failureType;
    private final long timestamp;
    private final String reason;

    public FailureEvent(String serviceId,
                        FailureType failureType,
                        String reason) {

        this.serviceId = serviceId;
        this.failureType = failureType;
        this.reason = reason;
        this.timestamp = System.currentTimeMillis();
    }

    public String getServiceId() {
        return serviceId;
    }

    public FailureType getFailureType() {
        return failureType;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public String getReason() {
        return reason;
    }
}