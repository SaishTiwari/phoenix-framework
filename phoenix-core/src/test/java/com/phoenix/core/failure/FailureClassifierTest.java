package com.phoenix.core.failure;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FailureClassifierTest {

    private final FailureClassifier classifier = new FailureClassifier();

    @Test
    void shouldClassifyHeartbeatTimeout() {
        assertEquals(
                FailureType.TIMEOUT,
                classifier.classify(FailureEvidence.HEARTBEAT_TIMEOUT)
        );
    }

    @Test
    void shouldClassifyConnectionFailure() {
        assertEquals(
                FailureType.NETWORK,
                classifier.classify(FailureEvidence.CONNECTION_FAILURE)
        );
    }

    @Test
    void shouldClassifyProcessTermination() {
        assertEquals(
                FailureType.CRASH,
                classifier.classify(FailureEvidence.PROCESS_TERMINATED)
        );
    }

    @Test
    void shouldClassifyDependencyUnavailable() {
        assertEquals(
                FailureType.DEPENDENCY,
                classifier.classify(FailureEvidence.DEPENDENCY_UNAVAILABLE)
        );
    }

    @Test
    void shouldClassifyUnknownEvidence() {
        assertEquals(
                FailureType.UNKNOWN,
                classifier.classify(FailureEvidence.UNKNOWN)
        );
    }

    @Test
    void shouldRejectNullEvidence() {
        assertThrows(
                NullPointerException.class,
                () -> classifier.classify(null)
        );
    }
}