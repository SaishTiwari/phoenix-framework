
package com.phoenix.core.process;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public record ProcessConfiguration(
        List<String> command,
        Path workingDirectory) {

    public ProcessConfiguration {

        Objects.requireNonNull(
                command,
                "Process command must not be null"
        );

        Objects.requireNonNull(
                workingDirectory,
                "Working directory must not be null"
        );

        if (command.isEmpty()) {
            throw new IllegalArgumentException(
                    "Process command must not be empty"
            );
        }

        for (String argument : command) {

            Objects.requireNonNull(
                    argument,
                    "Command arguments must not be null"
            );
        }

        if (command.getFirst().isBlank()) {
            throw new IllegalArgumentException(
                    "Executable must not be blank"
            );
        }

        command = List.copyOf(command);

        workingDirectory = workingDirectory
                .toAbsolutePath()
                .normalize();
    }
}
