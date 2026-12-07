
package com.phoenix.core.recovery;

import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ConcurrentRecoveryCoordinatorTest {

    private ServiceRegistry registry;

    private RecoveryEngine engine;

    private RecoveryCoordinator coordinator;

    @BeforeEach
    void setUp() {

        registry = new ServiceRegistry();

        engine = new RecoveryEngine();

        coordinator = new RecoveryCoordinator(
                registry,
                engine
        );
    }

    private ServiceInstance register(String serviceId) {

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        "payment",
                        "localhost",
                        8081
                );

        service.setStatus(ServiceStatus.UNHEALTHY);

        registry.register(service);

        return service;
    }

    private FailureEvent failure(String serviceId) {

        return new FailureEvent(
                serviceId,
                FailureType.CRASH,
                "Controlled failure"
        );
    }

    private RecoveryResult success(FailureEvent event) {

        return new RecoveryResult(
                event.getServiceId(),
                RecoveryStatus.SUCCEEDED,
                "Recovered"
        );
    }

    private void await(CountDownLatch latch) {

        try {

            if (!latch.await(5, TimeUnit.SECONDS)) {

                throw new AssertionError(
                        "Timed out waiting for latch"
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Test operation interrupted",
                    exception
            );
        }
    }

    @Test
    void shouldInitiallyHaveNoActiveRecoveries() {

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );

        assertFalse(
                coordinator.isRecoveryInProgress(
                        "payment-1"
                )
        );
    }

    @Test
    void shouldTrackRecoveryWhileExecuting()
            throws Exception {

        register("payment-1");

        CountDownLatch entered = new CountDownLatch(1);

        CountDownLatch release = new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    entered.countDown();

                    await(release);

                    return success(event);
                }
        );

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            Future<RecoveryResult> future =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-1")
                            )
                    );

            try {

                await(entered);

                assertTrue(
                        coordinator.isRecoveryInProgress(
                                "payment-1"
                        )
                );

                assertEquals(
                        1,
                        coordinator.getActiveRecoveryCount()
                );

            } finally {

                release.countDown();
            }

            assertTrue(
                    future.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldRejectConcurrentRecoveryForSameService()
            throws Exception {

        register("payment-1");

        AtomicInteger calls = new AtomicInteger();

        CountDownLatch entered = new CountDownLatch(1);

        CountDownLatch release = new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    calls.incrementAndGet();

                    entered.countDown();

                    await(release);

                    return success(event);
                }
        );

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            Future<RecoveryResult> first =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-1")
                            )
                    );

            try {

                await(entered);

                RecoveryResult duplicate =
                        coordinator.coordinate(
                                failure("payment-1")
                        );

                assertFalse(duplicate.successful());

                assertTrue(
                        duplicate.message()
                                .contains("already in progress")
                );

                assertEquals(1, calls.get());

            } finally {

                release.countDown();
            }

            assertTrue(
                    first.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }
    }

    @Test
    void shouldAllowConcurrentRecoveryForDifferentServices()
            throws Exception {

        register("payment-1");

        register("payment-2");

        CountDownLatch entered = new CountDownLatch(2);

        CountDownLatch release = new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    entered.countDown();

                    await(release);

                    return success(event);
                }
        );

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<RecoveryResult> first =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-1")
                            )
                    );

            Future<RecoveryResult> second =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-2")
                            )
                    );

            try {

                await(entered);

                assertEquals(
                        2,
                        coordinator.getActiveRecoveryCount()
                );

                assertTrue(
                        coordinator.isRecoveryInProgress(
                                "payment-1"
                        )
                );

                assertTrue(
                        coordinator.isRecoveryInProgress(
                                "payment-2"
                        )
                );

            } finally {

                release.countDown();
            }

            assertTrue(
                    first.get(5, TimeUnit.SECONDS)
                            .successful()
            );

            assertTrue(
                    second.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldRejectDuplicatesAcrossDifferentFailureTypes()
            throws Exception {

        register("payment-1");

        AtomicInteger networkCalls = new AtomicInteger();

        CountDownLatch entered = new CountDownLatch(1);

        CountDownLatch release = new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    entered.countDown();

                    await(release);

                    return success(event);
                }
        );

        engine.registerStrategy(
                FailureType.NETWORK,
                event -> {

                    networkCalls.incrementAndGet();

                    return success(event);
                }
        );

        try (ExecutorService executor =
                     Executors.newSingleThreadExecutor()) {

            Future<RecoveryResult> first =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-1")
                            )
                    );

            try {

                await(entered);

                RecoveryResult duplicate =
                        coordinator.coordinate(
                                new FailureEvent(
                                        "payment-1",
                                        FailureType.NETWORK,
                                        "Connection unavailable"
                                )
                        );

                assertFalse(duplicate.successful());

                assertEquals(0, networkCalls.get());

            } finally {

                release.countDown();
            }

            assertTrue(
                    first.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }
    }

    @Test
    void shouldReleaseReservationAfterSuccessfulRecovery() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                this::success
        );

        assertTrue(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertFalse(
                coordinator.isRecoveryInProgress(
                        "payment-1"
                )
        );
    }

    @Test
    void shouldReleaseReservationAfterFailedRecovery() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.FAILED,
                        "Recovery unsuccessful"
                )
        );

        assertFalse(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldReleaseReservationAfterPendingVerification() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> new RecoveryResult(
                        event.getServiceId(),
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Verification pending"
                )
        );

        RecoveryResult result =
                coordinator.coordinate(
                        failure("payment-1")
                );

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldReleaseReservationAfterException() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    throw new IllegalStateException(
                            "Unexpected recovery exception"
                    );
                }
        );

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.coordinate(
                        failure("payment-1")
                )
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldAllowAnotherRecoveryAfterException() {

        register("payment-1");

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    throw new IllegalStateException(
                            "Recovery exception"
                    );
                }
        );

        assertThrows(
                IllegalStateException.class,
                () -> coordinator.coordinate(
                        failure("payment-1")
                )
        );

        engine.registerStrategy(
                FailureType.CRASH,
                this::success
        );

        assertTrue(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );
    }

    @Test
    void shouldReleaseReservationForUnknownService() {

        assertFalse(
                coordinator.coordinate(
                        failure("unknown-service")
                ).successful()
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldReleaseReservationForIsolatedService() {

        ServiceInstance service =
                register("payment-1");

        service.setStatus(ServiceStatus.ISOLATED);

        assertFalse(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldSkipRecoveryWhenThreadIsInterrupted() {

        register("payment-1");

        AtomicInteger calls = new AtomicInteger();

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    calls.incrementAndGet();

                    return success(event);
                }
        );

        try {

            Thread.currentThread().interrupt();

            assertFalse(
                    coordinator.coordinate(
                            failure("payment-1")
                    ).successful()
            );

            assertEquals(0, calls.get());

            assertEquals(
                    0,
                    coordinator.getActiveRecoveryCount()
            );

            assertTrue(
                    Thread.currentThread().isInterrupted()
            );

        } finally {

            Thread.interrupted();
        }
    }

    @Test
    void shouldRejectNullServiceIdForRecoveryLookup() {

        assertThrows(
                NullPointerException.class,
                () -> coordinator.isRecoveryInProgress(null)
        );
    }

    @Test
    void shouldAllowOnlyOneRecoveryUnderConcurrentLoad()
            throws Exception {

        register("payment-1");

        AtomicInteger calls = new AtomicInteger();

        CountDownLatch entered = new CountDownLatch(1);

        CountDownLatch release = new CountDownLatch(1);

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    calls.incrementAndGet();

                    entered.countDown();

                    await(release);

                    return success(event);
                }
        );

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(8)) {

            Future<RecoveryResult> primary =
                    executor.submit(
                            () -> coordinator.coordinate(
                                    failure("payment-1")
                            )
                    );

            try {

                await(entered);

                List<Future<RecoveryResult>> duplicates =
                        new ArrayList<>();

                for (int i = 0; i < 20; i++) {

                    duplicates.add(
                            executor.submit(
                                    () -> coordinator.coordinate(
                                            failure("payment-1")
                                    )
                            )
                    );
                }

                for (Future<RecoveryResult> duplicate
                        : duplicates) {

                    assertFalse(
                            duplicate.get(
                                    5,
                                    TimeUnit.SECONDS
                            ).successful()
                    );
                }

                assertEquals(1, calls.get());

            } finally {

                release.countDown();
            }

            assertTrue(
                    primary.get(5, TimeUnit.SECONDS)
                            .successful()
            );
        }

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }

    @Test
    void shouldAllowSequentialRecoveries() {

        register("payment-1");

        AtomicInteger calls = new AtomicInteger();

        engine.registerStrategy(
                FailureType.CRASH,
                event -> {

                    calls.incrementAndGet();

                    return success(event);
                }
        );

        assertTrue(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertTrue(
                coordinator.coordinate(
                        failure("payment-1")
                ).successful()
        );

        assertEquals(2, calls.get());

        assertEquals(
                0,
                coordinator.getActiveRecoveryCount()
        );
    }
}
