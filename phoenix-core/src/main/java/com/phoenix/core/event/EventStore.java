
package com.phoenix.core.event;

import java.util.List;

public interface EventStore {

    void append(PhoenixEvent event);

    List<PhoenixEvent> snapshot();

    int size();

    long getEvictedEventCount();

    void clear();
}
