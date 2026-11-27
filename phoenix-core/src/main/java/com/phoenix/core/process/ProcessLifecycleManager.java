
package com.phoenix.core.process;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

public class ProcessLifecycleManager {

    private final ManagedProcessRegistry registry;

    private final long terminationTimeoutNanos;

    public ProcessLifecycleManager(
            ManagedProcessRegistry registry,
            Duration terminationTimeout) {

        this.registry = Objects.requireNonNull(
                registry,
                "Managed process registry must not be null"
        );

        Objects.requireNonNull(
                terminationTimeout,
                "Termination timeout must not be null"
        );

        if (terminationTimeout.isZero()
                || terminationTimeout.isNegative()) {

            throw new IllegalArgumentException(
                    "Termination timeout must be positive"
            );
        }

        this.terminationTimeoutNanos =
                terminationTimeout.toNanos();
    }

    public boolean start(String serviceId) {

        ManagedProcess managedProcess =
                registry.findById(serviceId).orElse(null);

        if (managedProcess == null) {
            return false;
        }

        synchronized (managedProcess) {
            return startProcess(managedProcess);
        }
    }

    public boolean stop(String serviceId) {

        ManagedProcess managedProcess =
                registry.findById(serviceId).orElse(null);

        if (managedProcess == null) {
            return false;
        }

        synchronized (managedProcess) {
            return stopProcess(managedProcess);
        }
    }

    public boolean restart(String serviceId) {

        ManagedProcess managedProcess =
                registry.findById(serviceId).orElse(null);

        if (managedProcess == null) {
            return false;
        }

        synchronized (managedProcess) {

            if (Thread.currentThread().isInterrupted()) {
                return false;
            }

            if (!stopProcess(managedProcess)) {
                return false;
            }

            return startProcess(managedProcess);
        }
    }

    private boolean startProcess(
            ManagedProcess managedProcess) {

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        Process existingProcess =
                managedProcess.getProcess().orElse(null);

        if (existingProcess != null
                && existingProcess.isAlive()) {

            return true;
        }

        ProcessConfiguration configuration =
                managedProcess.getConfiguration();

        ProcessBuilder processBuilder =
                new ProcessBuilder(
                        configuration.command()
                );

        processBuilder.directory(
                configuration.workingDirectory().toFile()
        );

        processBuilder.redirectOutput(
                ProcessBuilder.Redirect.INHERIT
        );

        processBuilder.redirectError(
                ProcessBuilder.Redirect.INHERIT
        );

        try {

            Process newProcess = processBuilder.start();

            if (!managedProcess.compareAndSetProcess(
                    existingProcess,
                    newProcess)) {

                newProcess.destroyForcibly();

                return false;
            }

            return true;

        } catch (IOException exception) {

            return false;
        }
    }

    private boolean stopProcess(
            ManagedProcess managedProcess) {

        if (Thread.currentThread().isInterrupted()) {
            return false;
        }

        Process currentProcess =
                managedProcess.getProcess().orElse(null);

        if (currentProcess == null) {
            return true;
        }

        if (!currentProcess.isAlive()) {

            return managedProcess.compareAndSetProcess(
                    currentProcess,
                    null
            );
        }

        try {

            currentProcess.destroy();

            boolean terminated = currentProcess.waitFor(
                    terminationTimeoutNanos,
                    TimeUnit.NANOSECONDS
            );

            if (!terminated) {

                currentProcess.destroyForcibly();

                terminated = currentProcess.waitFor(
                        terminationTimeoutNanos,
                        TimeUnit.NANOSECONDS
                );
            }

            if (!terminated) {
                return false;
            }

            return managedProcess.compareAndSetProcess(
                    currentProcess,
                    null
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            return false;
        }
    }
}
