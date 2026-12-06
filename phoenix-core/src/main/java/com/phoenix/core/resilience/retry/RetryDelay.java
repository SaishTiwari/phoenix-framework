
package com.phoenix.core.resilience.retry;

import java.time.Duration;

@FunctionalInterface
public interface RetryDelay {

    void waitFor(Duration duration)
            throws InterruptedException;
}
