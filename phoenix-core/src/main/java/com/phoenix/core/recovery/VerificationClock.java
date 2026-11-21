
package com.phoenix.core.recovery;

@FunctionalInterface
public interface VerificationClock {

    long nanoTime();
}
