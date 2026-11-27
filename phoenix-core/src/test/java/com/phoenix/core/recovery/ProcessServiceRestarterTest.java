
package com.phoenix.core.recovery;

import com.phoenix.core.process.ManagedProcessRegistry;
import com.phoenix.core.process.ProcessLifecycleManager;
import com.phoenix.core.registry.ServiceInstance;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ProcessServiceRestarterTest {

    private final ServiceInstance service =
            new ServiceInstance(
                    "payment-1",
                    "payment-service",
                    "localhost",
                    8081
            );

    private static class RecordingLifecycleManager
            extends ProcessLifecycleManager {

        private final boolean restartResult;

        private final AtomicReference<String> receivedServiceId =
                new AtomicReference<>();

        private final AtomicInteger restartCalls =
                new AtomicInteger();

        RecordingLifecycleManager(boolean restartResult) {

            super(
                    new ManagedProcessRegistry(),
                    Duration.ofSeconds(3)
            );

            this.restartResult = restartResult;
        }

        @Override
        public boolean restart(String serviceId) {

            receivedServiceId.set(serviceId);

            restartCalls.incrementAndGet();

            return restartResult;
        }
    }

    @Test
    void shouldDelegateRestartToLifecycleManager() {

        RecordingLifecycleManager manager =
                new RecordingLifecycleManager(true);

        ProcessServiceRestarter restarter =
                new ProcessServiceRestarter(manager);

        assertTrue(restarter.restart(service));

        assertEquals(
                "payment-1",
                manager.receivedServiceId.get()
        );

        assertEquals(
                1,
                manager.restartCalls.get()
        );
    }

    @Test
    void shouldPropagateFailedRestartResult() {

        RecordingLifecycleManager manager =
                new RecordingLifecycleManager(false);

        ProcessServiceRestarter restarter =
                new ProcessServiceRestarter(manager);

        assertFalse(restarter.restart(service));

        assertEquals(
                1,
                manager.restartCalls.get()
        );
    }

    @Test
    void shouldReturnFalseForUnmanagedService() {

        ProcessLifecycleManager manager =
                new ProcessLifecycleManager(
                        new ManagedProcessRegistry(),
                        Duration.ofSeconds(3)
                );

        ProcessServiceRestarter restarter =
                new ProcessServiceRestarter(manager);

        assertFalse(restarter.restart(service));
    }

    @Test
    void shouldRejectNullLifecycleManager() {

        assertThrows(
                NullPointerException.class,
                () -> new ProcessServiceRestarter(null)
        );
    }

    @Test
    void shouldRejectNullServiceInstance() {

        RecordingLifecycleManager manager =
                new RecordingLifecycleManager(true);

        ProcessServiceRestarter restarter =
                new ProcessServiceRestarter(manager);

        assertThrows(
                NullPointerException.class,
                () -> restarter.restart(null)
        );

        assertEquals(
                0,
                manager.restartCalls.get()
        );
    }
}
