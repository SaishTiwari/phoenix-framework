
package com.phoenix.core.recovery;

import java.time.Duration;

@FunctionalInterface
public interface VerificationDelay {

    void waitFor(Duration duration) throws InterruptedException;
}
