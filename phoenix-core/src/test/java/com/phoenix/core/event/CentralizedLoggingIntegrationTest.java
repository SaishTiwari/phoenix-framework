
package com.phoenix.core.event;

import com.phoenix.core.failure.FailureDetector;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.recovery.*;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.resilience.ResilientExecutor;
import com.phoenix.core.resilience.circuitbreaker.*;
import com.phoenix.core.resilience.retry.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class CentralizedLoggingIntegrationTest {

    private final InMemoryEventStore store =
            new InMemoryEventStore(1000);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(store);

    private final EventTimeline timeline =
            new EventTimeline(store);

    private final ServiceRegistry registry =
            new ServiceRegistry(publisher);

    private final AtomicBoolean heartbeatExpired =
            new AtomicBoolean(false);

    private final AtomicBoolean serviceHealthy =
            new AtomicBoolean(true);

    private final HeartbeatMonitor heartbeatMonitor =
            new HeartbeatMonitor(
                    registry,
                    5000,
                    publisher
            ) {

                @Override
                public boolean hasTimedOut(String serviceId) {

                    return heartbeatExpired.get();
                }
            };

    private final ActiveHealthChecker healthChecker =
            new ActiveHealthChecker(
                    registry,
                    service -> serviceHealthy.get(),
                    publisher
            );

    private final FailureDetector failureDetector =
            new FailureDetector(
                    registry,
                    heartbeatMonitor,
                    publisher
            );

    private final RecoveryEngine recoveryEngine =
            new RecoveryEngine(publisher);

    private final CircuitBreakerRegistry breakerRegistry =
            new CircuitBreakerRegistry(
                    new CircuitBreakerConfiguration(
                            3,
                            Duration.ofHours(1)
                    ),
                    publisher
            );

    private final RetryExecutor retryExecutor =
            new RetryExecutor(
                    new ExponentialBackoffPolicy(
                            5,
                            Duration.ofMillis(100),
                            Duration.ofSeconds(1),
                            2
                    ),
                    duration -> {},
                    publisher
            );

    private final ResilientExecutor resilientExecutor =
            new ResilientExecutor(
                    breakerRegistry,
                    retryExecutor
            );

    private ServiceInstance registerService(String serviceId) {

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        "payment",
                        "localhost",
                        8081
                );

        registry.register(service);

        return service;
    }

    private List<PhoenixEventType> getEventTypes(
            String serviceId) {

        return timeline.getServiceTimeline(serviceId)
                .stream()
                .map(PhoenixEvent::type)
                .toList();
    }

    @Test
    void shouldRecordCompleteFailureAndIsolationLifecycle() {

        ServiceInstance service =
                registerService("payment-1");

        heartbeatMonitor.recordHeartbeat("payment-1");

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        heartbeatExpired.set(true);

        serviceHealthy.set(false);

        assertFalse(
                heartbeatMonitor.checkServiceHealth(
                        "payment-1"
                )
        );

        assertFalse(
                healthChecker.checkHealth("payment-1")
        );

        FailureEvent failure =
                failureDetector.detectHeartbeatFailure(
                        "payment-1"
                );

        assertNotNull(failure);

        assertEquals(
                FailureType.TIMEOUT,
                failure.getFailureType()
        );

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        RecoveryResult result =
                recoveryEngine.recover(failure);

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.HEARTBEAT_RECEIVED,
                        PhoenixEventType.HEARTBEAT_TIMEOUT,
                        PhoenixEventType.HEALTH_CHECK_FAILED,
                        PhoenixEventType.FAILURE_DETECTED,
                        PhoenixEventType.FAILURE_CLASSIFIED,
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_ISOLATED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                getEventTypes("payment-1")
        );
    }

    @Test
    void shouldRecordCompleteRestartRecoveryLifecycle() {

        ServiceInstance service =
                registerService("payment-1");

        serviceHealthy.set(false);

        assertFalse(
                healthChecker.checkHealth("payment-1")
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );

        HealthVerificationRunner verificationRunner =
                new HealthVerificationRunner(
                        healthChecker,
                        new HealthVerificationPolicy(
                                3,
                                Duration.ZERO,
                                Duration.ofSeconds(5)
                        ),
                        duration -> {}
                );

        RestartRecoveryStrategy restartStrategy =
                new RestartRecoveryStrategy(
                        registry,
                        instance -> {

                            serviceHealthy.set(true);

                            return true;
                        },
                        verificationRunner,
                        publisher
                );

        recoveryEngine.registerStrategy(
                FailureType.CRASH,
                restartStrategy
        );

        RecoveryResult result =
                recoveryEngine.recover(
                        new FailureEvent(
                                "payment-1",
                                FailureType.CRASH,
                                "Controlled process failure"
                        )
                );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.HEALTH_CHECK_FAILED,
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_RESTARTED,
                        PhoenixEventType.HEALTH_CHECK_SUCCEEDED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                getEventTypes("payment-1")
        );
    }

    @Test
    void shouldRecordCompleteResilienceLifecycle() {

        registerService("payment-1");

        AtomicInteger actualAttempts =
                new AtomicInteger();

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> resilientExecutor.execute(
                        "payment-1",
                        () -> {

                            actualAttempts.incrementAndGet();

                            throw new IOException(
                                    "Service unavailable"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        assertEquals(3, actualAttempts.get());

        assertEquals(
                CircuitBreakerState.OPEN,
                breakerRegistry.getOrCreate("payment-1")
                        .getState()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED,
                        PhoenixEventType.RETRY_SCHEDULED,
                        PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED
                ),
                getEventTypes("payment-1")
        );
    }

    @Test
    void shouldCombineMonitoringRecoveryAndResilienceEvents() {

        registerService("payment-1");

        heartbeatMonitor.recordHeartbeat("payment-1");

        heartbeatExpired.set(true);

        FailureEvent failure =
                failureDetector.detectHeartbeatFailure(
                        "payment-1"
                );

        assertNotNull(failure);

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        assertTrue(
                recoveryEngine.recover(failure)
                        .successful()
        );

        assertThrows(
                CircuitBreakerOpenException.class,
                () -> resilientExecutor.execute(
                        "payment-1",
                        () -> {
                            throw new IOException(
                                    "Service unavailable"
                            );
                        },
                        exception -> true,
                        exception -> true
                )
        );

        List<PhoenixEventType> types =
                getEventTypes("payment-1");

        assertTrue(
                types.contains(
                        PhoenixEventType.HEARTBEAT_RECEIVED
                )
        );

        assertTrue(
                types.contains(
                        PhoenixEventType.FAILURE_DETECTED
                )
        );

        assertTrue(
                types.contains(
                        PhoenixEventType.RECOVERY_SUCCEEDED
                )
        );

        assertTrue(
                types.contains(
                        PhoenixEventType.CIRCUIT_BREAKER_OPENED
                )
        );

        assertTrue(
                types.contains(
                        PhoenixEventType.CIRCUIT_BREAKER_REQUEST_REJECTED
                )
        );

        assertEquals(
                12,
                timeline.getServiceTimeline("payment-1")
                        .size()
        );
    }

    @Test
    void shouldKeepServiceTimelinesIndependent() {

        registerService("payment-1");

        registerService("payment-2");

        heartbeatMonitor.recordHeartbeat("payment-1");

        heartbeatMonitor.recordHeartbeat("payment-2");

        assertEquals(
                2,
                timeline.getServiceTimeline("payment-1")
                        .size()
        );

        assertEquals(
                2,
                timeline.getServiceTimeline("payment-2")
                        .size()
        );

        assertEquals(4, timeline.size());

        assertTrue(
                timeline.getServiceTimeline("payment-1")
                        .stream()
                        .allMatch(event ->
                                event.serviceId()
                                        .equals("payment-1")
                        )
        );
    }

    @Test
    void shouldQueryRecoveryUsingActualCorrelationId() {

        registerService("payment-1");

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        recoveryEngine.recover(
                new FailureEvent(
                        "payment-1",
                        FailureType.TIMEOUT,
                        "Controlled timeout"
                )
        );

        PhoenixEvent started =
                timeline.getEventsByType(
                        PhoenixEventType.RECOVERY_STARTED
                ).getFirst();

        String recoveryId =
                started.metadata().get("recoveryId");

        assertNotNull(recoveryId);

        List<PhoenixEvent> recoveryEvents =
                timeline.getRecoveryTimeline(recoveryId);

        assertEquals(2, recoveryEvents.size());

        assertEquals(
                PhoenixEventType.RECOVERY_STARTED,
                recoveryEvents.getFirst().type()
        );

        assertEquals(
                PhoenixEventType.RECOVERY_SUCCEEDED,
                recoveryEvents.getLast().type()
        );
    }

    @Test
    void shouldQueryRetryUsingActualExecutionId()
            throws Exception {

        registerService("payment-1");

        AtomicInteger attempts =
                new AtomicInteger();

        String result = resilientExecutor.execute(
                "payment-1",
                () -> {

                    if (attempts.incrementAndGet() == 1) {

                        throw new IOException(
                                "Temporary failure"
                        );
                    }

                    return "SUCCESS";
                },
                exception -> true,
                exception -> true
        );

        assertEquals("SUCCESS", result);

        PhoenixEvent scheduled =
                timeline.getEventsByType(
                        PhoenixEventType.RETRY_SCHEDULED
                ).getFirst();

        String executionId =
                scheduled.metadata().get("executionId");

        assertNotNull(executionId);

        List<PhoenixEvent> retryEvents =
                timeline.getRetryTimeline(executionId);

        assertEquals(2, retryEvents.size());

        assertEquals(
                PhoenixEventType.RETRY_SCHEDULED,
                retryEvents.getFirst().type()
        );

        assertEquals(
                PhoenixEventType.RETRY_SUCCEEDED,
                retryEvents.getLast().type()
        );
    }

    @Test
    void shouldCalculateRecoveryOutcomeCounts() {

        registerService("payment-1");

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        recoveryEngine.recover(
                new FailureEvent(
                        "payment-1",
                        FailureType.TIMEOUT,
                        "Controlled timeout"
                )
        );

        recoveryEngine.recover(
                new FailureEvent(
                        "payment-1",
                        FailureType.CRASH,
                        "No registered strategy"
                )
        );

        long successful = timeline.count(
                EventQuery.builder()
                        .eventType(
                                PhoenixEventType.RECOVERY_SUCCEEDED
                        )
                        .build()
        );

        long failed = timeline.count(
                EventQuery.builder()
                        .eventType(
                                PhoenixEventType.RECOVERY_FAILED
                        )
                        .build()
        );

        assertEquals(1L, successful);

        assertEquals(1L, failed);

        double successRate =
                successful * 100.0 / (successful + failed);

        assertEquals(50.0, successRate, 0.001);
    }

    @Test
    void shouldExtractRecoveryExecutionDuration() {

        registerService("payment-1");

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        recoveryEngine.recover(
                new FailureEvent(
                        "payment-1",
                        FailureType.TIMEOUT,
                        "Controlled timeout"
                )
        );

        PhoenixEvent completed =
                timeline.getEventsByType(
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ).getFirst();

        long durationNanos = Long.parseLong(
                completed.metadata().get("durationNanos")
        );

        long durationMillis = Long.parseLong(
                completed.metadata().get("durationMillis")
        );

        assertTrue(durationNanos >= 0);

        assertEquals(
                durationNanos / 1_000_000,
                durationMillis
        );
    }

    @Test
    void shouldContinueFrameworkOperationsAfterListenerFailure() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Diagnostic listener failed"
            );
        });

        ServiceInstance service =
                registerService("payment-1");

        heartbeatMonitor.recordHeartbeat("payment-1");

        recoveryEngine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        RecoveryResult result = assertDoesNotThrow(
                () -> recoveryEngine.recover(
                        new FailureEvent(
                                "payment-1",
                                FailureType.TIMEOUT,
                                "Controlled timeout"
                        )
                )
        );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(5, timeline.size());

        assertEquals(
                5L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldMaintainBoundedStorageDuringFrameworkActivity() {

        InMemoryEventStore boundedStore =
                new InMemoryEventStore(10);

        CentralizedEventPublisher boundedPublisher =
                new CentralizedEventPublisher(boundedStore);

        ServiceRegistry boundedRegistry =
                new ServiceRegistry(boundedPublisher);

        HeartbeatMonitor boundedMonitor =
                new HeartbeatMonitor(
                        boundedRegistry,
                        5000,
                        boundedPublisher
                );

        boundedRegistry.register(
                new ServiceInstance(
                        "payment-1",
                        "payment",
                        "localhost",
                        8081
                )
        );

        for (int i = 0; i < 100; i++) {

            boundedMonitor.recordHeartbeat("payment-1");
        }

        EventTimeline boundedTimeline =
                new EventTimeline(boundedStore);

        assertEquals(10, boundedTimeline.size());

        assertEquals(
                91L,
                boundedTimeline.getEvictedEventCount()
        );

        assertTrue(
                boundedTimeline.getAllEvents()
                        .stream()
                        .allMatch(event ->
                                event.type()
                                        == PhoenixEventType.HEARTBEAT_RECEIVED
                        )
        );
    }

    @Test
    void shouldRecordCompleteServiceRegistrationLifecycle() {

        registerService("payment-1");

        heartbeatMonitor.recordHeartbeat("payment-1");

        assertNotNull(
                registry.deregister("payment-1")
        );

        assertNull(
                registry.findById("payment-1")
        );

        assertEquals(
                List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.HEARTBEAT_RECEIVED,
                        PhoenixEventType.SERVICE_DEREGISTERED
                ),
                getEventTypes("payment-1")
        );
    }
}
