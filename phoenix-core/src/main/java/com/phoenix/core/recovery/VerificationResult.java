
package com.phoenix.core.recovery;

import java.util.Objects;

public record VerificationResult(
        VerificationStatus status,
        int attemptsPerformed
) {

    public VerificationResult {

        Objects.requireNonNull(
                status,
                "Verification status must not be null"
        );

        if (attemptsPerformed < 0) {
            throw new IllegalArgumentException(
                    "Attempts performed cannot be negative"
            );
        }

        if (status == VerificationStatus.VERIFIED
                && attemptsPerformed == 0) {
            throw new IllegalArgumentException(
                    "Successful verification requires at least one attempt"
            );
        }
    }

    public boolean verified() {
        return status == VerificationStatus.VERIFIED;
    }
}
