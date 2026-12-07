
package com.phoenix.demo;

import java.net.URI;
import java.util.Objects;

public record DemoServiceDefinition(
        String serviceId,
        String serviceName,
        int port) {

    public DemoServiceDefinition {

        validateIdentifier(serviceId);
        validateIdentifier(serviceName);

        if (port < 1 || port > 65535) {

            throw new IllegalArgumentException(
                    "Port must be between 1 and 65535"
            );
        }
    }

    private static void validateIdentifier(String value) {

        Objects.requireNonNull(value);

        if (!value.matches("[A-Za-z0-9_-]+")) {

            throw new IllegalArgumentException(
                    "Invalid service identifier"
            );
        }
    }

    public String host() {

        return "127.0.0.1";
    }

    public URI baseUri() {

        return URI.create(
                "http://" + host() + ":" + port
        );
    }

    public URI healthUri() {

        return baseUri().resolve("/health");
    }

    public URI applicationUri() {

        return baseUri().resolve("/service");
    }

    public URI informationUri() {

        return baseUri().resolve("/info");
    }

    public URI metricsUri() {

        return baseUri().resolve("/metrics");
    }

    public URI failureControlUri() {

        return baseUri().resolve("/failure");
    }
}
