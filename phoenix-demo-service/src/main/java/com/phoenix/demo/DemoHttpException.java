
package com.phoenix.demo;

import java.io.IOException;

public final class DemoHttpException extends IOException {

    private final String serviceId;
    private final int statusCode;
    private final String responseBody;

    public DemoHttpException(
            String serviceId,
            int statusCode,
            String responseBody) {

        super("Service " + serviceId
                + " returned HTTP " + statusCode);

        this.serviceId = serviceId;
        this.statusCode = statusCode;
        this.responseBody = responseBody;
    }

    public String getServiceId() {
        return serviceId;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public boolean isRetryable() {
        return statusCode == 408
                || statusCode == 429
                || statusCode >= 500;
    }
}
