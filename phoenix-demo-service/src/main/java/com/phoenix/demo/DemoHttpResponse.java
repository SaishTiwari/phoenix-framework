
package com.phoenix.demo;

import java.time.Duration;
import java.util.Objects;

public record DemoHttpResponse(
        String requestedServiceId,
        String respondingServiceId,
        int statusCode,
        String body,
        Duration duration) {

    public DemoHttpResponse {

        Objects.requireNonNull(requestedServiceId);
        Objects.requireNonNull(respondingServiceId);
        Objects.requireNonNull(body);
        Objects.requireNonNull(duration);

        if (statusCode < 100 || statusCode > 599) {
            throw new IllegalArgumentException(
                    "Invalid HTTP status code"
            );
        }

        if (duration.isNegative()) {
            throw new IllegalArgumentException(
                    "Duration cannot be negative"
            );
        }
    }

    public boolean isSuccessful() {
        return statusCode >= 200 && statusCode < 300;
    }

    public boolean isRerouted() {
        return !requestedServiceId.equals(respondingServiceId);
    }
}
