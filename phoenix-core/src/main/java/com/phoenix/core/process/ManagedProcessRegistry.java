
package com.phoenix.core.process;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class ManagedProcessRegistry {

    private final ConcurrentMap<String, ManagedProcess>
            managedProcesses = new ConcurrentHashMap<>();

    public boolean register(
            String serviceId,
            ProcessConfiguration configuration) {

        ManagedProcess managedProcess =
                new ManagedProcess(
                        serviceId,
                        configuration
                );

        return managedProcesses.putIfAbsent(
                serviceId,
                managedProcess
        ) == null;
    }

    public Optional<ManagedProcess> findById(
            String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        return Optional.ofNullable(
                managedProcesses.get(serviceId)
        );
    }

    public boolean contains(String serviceId) {

        Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        return managedProcesses.containsKey(serviceId);
    }

    public int size() {
        return managedProcesses.size();
    }
}
