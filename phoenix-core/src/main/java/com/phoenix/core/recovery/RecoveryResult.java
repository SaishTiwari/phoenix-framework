
package com.phoenix.core.recovery;

import java.util.Objects;

public record RecoveryResult(
        String serviceId,
        RecoveryStatus status,
        String message
) {

    public RecoveryResult {
        Objects.requireNonNull(serviceId, "Service ID must not be null");
        Objects.requireNonNull(status, "Recovery status must not be null");
        Objects.requireNonNull(message, "Recovery message must not be null");
    }

    public RecoveryResult(
            String serviceId,
            boolean successful,
            String message
    ) {
        this(
                serviceId,
                successful ? RecoveryStatus.SUCCEEDED : RecoveryStatus.FAILED,
                message
        );
    }

    public boolean successful() {
        return status == RecoveryStatus.SUCCEEDED;
    }
}
