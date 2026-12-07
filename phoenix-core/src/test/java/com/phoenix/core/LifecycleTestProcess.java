
package com.phoenix.core;

import java.util.concurrent.CountDownLatch;

public final class LifecycleTestProcess {

    private LifecycleTestProcess() {
    }

    public static void main(String[] args)
            throws InterruptedException {

        new CountDownLatch(1).await();
    }
}
