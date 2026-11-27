
package com.phoenix.core.process;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ManagedProcessTest {

    private final ProcessConfiguration configuration =
            new ProcessConfiguration(
                    List.of("java", "-version"),
                    Path.of(".")
            );

    @Test
    void shouldCreateManagedProcess() {

        ManagedProcess managedProcess =
                new ManagedProcess(
                        "payment-1",
                        configuration
                );

        assertEquals(
                "payment-1",
                managedProcess.getServiceId()
        );

        assertSame(
                configuration,
                managedProcess.getConfiguration()
        );
    }

    @Test
    void shouldInitiallyHaveNoProcessReference() {

        ManagedProcess managedProcess =
                new ManagedProcess(
                        "payment-1",
                        configuration
                );

        assertTrue(
                managedProcess.getProcess().isEmpty()
        );
    }

    @Test
    void shouldInitiallyNotBeRunning() {

        ManagedProcess managedProcess =
                new ManagedProcess(
                        "payment-1",
                        configuration
                );

        assertFalse(managedProcess.isRunning());
    }

    @Test
    void shouldRejectNullServiceId() {

        assertThrows(
                NullPointerException.class,
                () -> new ManagedProcess(
                        null,
                        configuration
                )
        );
    }

    @Test
    void shouldRejectBlankServiceId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ManagedProcess(
                        "   ",
                        configuration
                )
        );
    }

    @Test
    void shouldRejectNullConfiguration() {

        assertThrows(
                NullPointerException.class,
                () -> new ManagedProcess(
                        "payment-1",
                        null
                )
        );
    }
}
