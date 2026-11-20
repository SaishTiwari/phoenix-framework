package com.phoenix.core.recovery;

public record RecoveryResult(
        String serviceId,
        boolean successful,
        String message
) {
}