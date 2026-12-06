
package com.phoenix.core.event;

@FunctionalInterface
public interface EventListener {

    void onEvent(PhoenixEvent event);
}
