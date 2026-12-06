
package com.phoenix.core.resilience.retry;

import java.time.Duration;

public class ThreadRetryDelay implements RetryDelay {

    @Override
    public void waitFor(Duration duration)
            throws InterruptedException {

        Thread.sleep(duration);
    }
}
