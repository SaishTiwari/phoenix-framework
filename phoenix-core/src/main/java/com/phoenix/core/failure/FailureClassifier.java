package com.phoenix.core.failure;

import java.util.Objects;

public class FailureClassifier {

    public FailureType classify(FailureEvidence evidence) {

        Objects.requireNonNull(
                evidence,
                "Failure evidence must not be null"
        );

        return switch (evidence) {
            case HEARTBEAT_TIMEOUT -> FailureType.TIMEOUT;
            case CONNECTION_FAILURE -> FailureType.NETWORK;
            case PROCESS_TERMINATED -> FailureType.CRASH;
            case DEPENDENCY_UNAVAILABLE -> FailureType.DEPENDENCY;
            case UNKNOWN -> FailureType.UNKNOWN;
        };
    }
}