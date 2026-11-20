package com.phoenix.core.failure;

public enum FailureEvidence {
    HEARTBEAT_TIMEOUT,
    CONNECTION_FAILURE,
    PROCESS_TERMINATED,
    DEPENDENCY_UNAVAILABLE,
    UNKNOWN
}