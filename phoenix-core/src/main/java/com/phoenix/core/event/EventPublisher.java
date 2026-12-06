
package com.phoenix.core.event;

@FunctionalInterface
public interface EventPublisher {

    void publish(PhoenixEvent event);

    static EventPublisher noOp() {

        return event -> {};
    }
}
