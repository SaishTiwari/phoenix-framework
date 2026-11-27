
package com.phoenix.core.process;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

public class ManagedProcess {

    private final String serviceId;

    private final ProcessConfiguration configuration;

    private final AtomicReference<Process> process =
            new AtomicReference<>();

    public ManagedProcess(
            String serviceId,
            ProcessConfiguration configuration) {

        this.serviceId = Objects.requireNonNull(
                serviceId,
                "Service ID must not be null"
        );

        if (serviceId.isBlank()) {
            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        this.configuration = Objects.requireNonNull(
                configuration,
                "Process configuration must not be null"
        );
    }

    public String getServiceId() {
        return serviceId;
    }

    public ProcessConfiguration getConfiguration() {
        return configuration;
    }

    public Optional<Process> getProcess() {
        return Optional.ofNullable(process.get());
    }

    public boolean compareAndSetProcess(
            Process expectedProcess,
            Process newProcess) {

        return process.compareAndSet(
                expectedProcess,
                newProcess
        );
    }

    public boolean isRunning() {

        Process currentProcess = process.get();

        return currentProcess != null
                && currentProcess.isAlive();
    }
}
