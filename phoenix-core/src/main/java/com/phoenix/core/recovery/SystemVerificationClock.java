
package com.phoenix.core.recovery;

public final class SystemVerificationClock implements VerificationClock {

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }
}
