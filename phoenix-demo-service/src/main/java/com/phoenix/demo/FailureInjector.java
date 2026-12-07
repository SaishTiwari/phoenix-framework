package com.phoenix.demo;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

public final class FailureInjector {

    private final AtomicReference<FailureConfiguration>
            configuration = new AtomicReference<>(
            FailureConfiguration.normal()
    );

    public void configure(
            FailureConfiguration newConfiguration) {

        configuration.set(
                Objects.requireNonNull(newConfiguration)
        );
    }

    public FailureConfiguration getConfiguration() {

        return configuration.get();
    }

    public FailureMode getMode() {

        return configuration.get().mode();
    }

    public void reset() {

        configuration.set(
                FailureConfiguration.normal()
        );
    }

    public int evaluateHealthRequest()
            throws InterruptedException {

        return evaluate(true);
    }

    public int evaluateApplicationRequest()
            throws InterruptedException {

        return evaluate(false);
    }

    private int evaluate(boolean healthRequest)
            throws InterruptedException {

        FailureConfiguration current =
                configuration.get();

        return switch (current.mode()) {

            case NORMAL -> 200;

            case UNAVAILABLE -> 503;

            case APPLICATION_ERROR ->
                    healthRequest ? 200 : 500;

            case LATENCY -> {

                Thread.sleep(current.delayMillis());

                yield 200;
            }
        };
    }
}