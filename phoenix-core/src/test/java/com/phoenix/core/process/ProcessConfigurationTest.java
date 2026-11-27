
package com.phoenix.core.process;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProcessConfigurationTest {

    @Test
    void shouldCreateValidProcessConfiguration() {

        List<String> command = List.of(
                "java",
                "-jar",
                "payment-service.jar"
        );

        Path directory = Path.of("services/payment");

        ProcessConfiguration configuration =
                new ProcessConfiguration(command, directory);

        assertEquals(command, configuration.command());

        assertEquals(
                directory.toAbsolutePath().normalize(),
                configuration.workingDirectory()
        );
    }

    @Test
    void shouldRejectNullCommand() {

        assertThrows(
                NullPointerException.class,
                () -> new ProcessConfiguration(
                        null,
                        Path.of(".")
                )
        );
    }

    @Test
    void shouldRejectEmptyCommand() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProcessConfiguration(
                        List.of(),
                        Path.of(".")
                )
        );
    }

    @Test
    void shouldRejectNullWorkingDirectory() {

        assertThrows(
                NullPointerException.class,
                () -> new ProcessConfiguration(
                        List.of("java"),
                        null
                )
        );
    }

    @Test
    void shouldRejectNullCommandArgument() {

        List<String> command = Arrays.asList(
                "java",
                null,
                "payment-service.jar"
        );

        assertThrows(
                NullPointerException.class,
                () -> new ProcessConfiguration(
                        command,
                        Path.of(".")
                )
        );
    }

    @Test
    void shouldRejectEmptyExecutable() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProcessConfiguration(
                        List.of("", "-version"),
                        Path.of(".")
                )
        );
    }

    @Test
    void shouldRejectBlankExecutable() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ProcessConfiguration(
                        List.of("   ", "-version"),
                        Path.of(".")
                )
        );
    }

    @Test
    void shouldDefensivelyCopyCommand() {

        List<String> originalCommand =
                new ArrayList<>(
                        List.of("java", "-version")
                );

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        originalCommand,
                        Path.of(".")
                );

        originalCommand.set(0, "modified");
        originalCommand.add("extra-argument");

        assertEquals(
                List.of("java", "-version"),
                configuration.command()
        );
    }

    @Test
    void shouldExposeUnmodifiableCommand() {

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        List.of("java", "-version"),
                        Path.of(".")
                );

        assertThrows(
                UnsupportedOperationException.class,
                () -> configuration.command()
                        .add("extra-argument")
        );
    }

    @Test
    void shouldConvertWorkingDirectoryToAbsolutePath() {

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        List.of("java"),
                        Path.of("services/payment")
                );

        assertTrue(
                configuration.workingDirectory()
                        .isAbsolute()
        );
    }

    @Test
    void shouldNormalizeWorkingDirectory() {

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        List.of("java"),
                        Path.of("services/../services/payment")
                );

        assertEquals(
                Path.of("services/payment")
                        .toAbsolutePath()
                        .normalize(),
                configuration.workingDirectory()
        );
    }

    @Test
    void shouldPreserveArgumentsContainingSpaces() {

        List<String> command = List.of(
                "java",
                "-jar",
                "payment service.jar"
        );

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        command,
                        Path.of(".")
                );

        assertEquals(
                "payment service.jar",
                configuration.command().get(2)
        );

        assertEquals(
                3,
                configuration.command().size()
        );
    }

    @Test
    void shouldAllowEmptyNonExecutableArgument() {

        List<String> command = List.of(
                "java",
                ""
        );

        ProcessConfiguration configuration =
                new ProcessConfiguration(
                        command,
                        Path.of(".")
                );

        assertEquals(
                "",
                configuration.command().get(1)
        );
    }
}
