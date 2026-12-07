
package com.phoenix.demo;

import com.phoenix.core.process.ProcessConfiguration;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoProcessFactoryTest {

    private final DemoProcessFactory factory =
            DemoProcessFactory.fromCurrentJvm();

    @Test
    void shouldResolveJavaExecutable() {

        assertTrue(
                Files.isExecutable(
                        factory.getJavaExecutable()
                )
        );
    }

    @Test
    void shouldResolveClasspath() {

        assertFalse(
                factory.getClasspath().isBlank()
        );
    }

    @Test
    void shouldResolveWorkingDirectory() {

        assertTrue(
                Files.isDirectory(
                        factory.getWorkingDirectory()
                )
        );
    }

    @Test
    void shouldCreateProcessConfiguration() {

        ProcessConfiguration configuration =
                factory.create(
                        new DemoServiceDefinition(
                                "payment-1",
                                "payment",
                                9001
                        )
                );

        assertNotNull(configuration);
    }

    @Test
    void shouldGenerateCorrectProcessCommand() {

        ProcessConfiguration configuration =
                factory.create(
                        new DemoServiceDefinition(
                                "payment-1",
                                "payment",
                                9001
                        )
                );

        List<String> command =
                configuration.command();

        assertEquals(7, command.size());

        assertEquals(
                factory.getJavaExecutable().toString(),
                command.get(0)
        );

        assertEquals("-cp", command.get(1));

        assertEquals(
                factory.getClasspath(),
                command.get(2)
        );

        assertEquals(
                DemoServiceApplication.class.getName(),
                command.get(3)
        );

        assertEquals("payment-1", command.get(4));
        assertEquals("payment", command.get(5));
        assertEquals("9001", command.get(6));
    }

    @Test
    void shouldUseConfiguredWorkingDirectory() {

        ProcessConfiguration configuration =
                factory.create(
                        new DemoServiceDefinition(
                                "payment-1",
                                "payment",
                                9001
                        )
                );

        assertEquals(
                factory.getWorkingDirectory(),
                configuration.workingDirectory()
        );
    }

    @Test
    void shouldGenerateIndependentServiceCommands() {

        ProcessConfiguration first =
                factory.create(
                        new DemoServiceDefinition(
                                "payment-1",
                                "payment",
                                9001
                        )
                );

        ProcessConfiguration second =
                factory.create(
                        new DemoServiceDefinition(
                                "payment-2",
                                "payment",
                                9002
                        )
                );

        assertNotEquals(
                first.command(),
                second.command()
        );
    }

    @Test
    void shouldRejectNullServiceDefinition() {

        assertThrows(
                NullPointerException.class,
                () -> factory.create(null)
        );
    }

    @Test
    void shouldRejectInvalidJavaExecutable() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoProcessFactory(
                        Path.of(
                                "nonexistent-java-executable"
                        ),
                        factory.getClasspath(),
                        factory.getWorkingDirectory()
                )
        );
    }

    @Test
    void shouldRejectEmptyClasspath() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoProcessFactory(
                        factory.getJavaExecutable(),
                        "",
                        factory.getWorkingDirectory()
                )
        );
    }

    @Test
    void shouldRejectInvalidWorkingDirectory() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DemoProcessFactory(
                        factory.getJavaExecutable(),
                        factory.getClasspath(),
                        Path.of(
                                "nonexistent-working-directory"
                        )
                )
        );
    }
}
