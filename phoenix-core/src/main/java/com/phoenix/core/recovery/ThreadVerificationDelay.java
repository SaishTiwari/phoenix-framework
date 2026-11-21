
package com.phoenix.core.recovery;

import java.time.Duration;
import java.util.Objects;

public class ThreadVerificationDelay implements VerificationDelay {

    @Override
    public void waitFor(Duration duration) throws InterruptedException {
        Objects.requireNonNull(duration, "Duration must not be null");

        Thread.sleep(duration);
    }
}
