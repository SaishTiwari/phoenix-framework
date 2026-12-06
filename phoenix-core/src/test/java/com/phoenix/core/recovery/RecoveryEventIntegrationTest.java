
package com.phoenix.core.recovery;

import com.phoenix.core.event.CentralizedEventPublisher;
import com.phoenix.core.event.EventSeverity;
import com.phoenix.core.event.InMemoryEventStore;
import com.phoenix.core.event.PhoenixEvent;
import com.phoenix.core.event.PhoenixEventType;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RecoveryEventIntegrationTest {

    private final InMemoryEventStore eventStore =
            new InMemoryEventStore(100);

    private final CentralizedEventPublisher publisher =
            new CentralizedEventPublisher(eventStore);

    private final ServiceRegistry registry =
            new ServiceRegistry(publisher);

    private final RecoveryEngine engine =
            new RecoveryEngine(publisher);

    private ServiceInstance service;

    @BeforeEach
    void setUp() {

        service = new ServiceInstance(
                "payment-1",
                "payment",
                "localhost",
                8081
        );

        service.setStatus(ServiceStatus.UNHEALTHY);

        registry.register(service);

        eventStore.clear();
    }

    private FailureEvent createFailure(FailureType type) {

        return new FailureEvent(
                "payment-1",
                type,
                "Controlled service failure"
        );
    }

    private PhoenixEvent firstEvent() {

        return eventStore.snapshot().getFirst();
    }

    private PhoenixEvent lastEvent() {

        return eventStore.snapshot().getLast();
    }

    private List<PhoenixEventType> eventTypes() {

        return eventStore.snapshot()
                .stream()
                .map(PhoenixEvent::type)
                .toList();
    }

    private HealthVerificationRunner createRunner(
            boolean healthy) {

        ActiveHealthChecker checker =
                new ActiveHealthChecker(
                        registry,
                        instance -> healthy,
                        publisher
                );

        return new HealthVerificationRunner(
                checker,
                new HealthVerificationPolicy(
                        2,
                        Duration.ZERO,
                        Duration.ofSeconds(5)
                ),
                duration -> {}
        );
    }

    @Test
    void shouldPublishSuccessfulRecoveryEvents() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        RecoveryStatus.SUCCEEDED,
                        "Recovery completed"
                )
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertTrue(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes()
        );

        assertEquals(
                EventSeverity.INFO,
                lastEvent().severity()
        );
    }

    @Test
    void shouldCorrelateRecoveryStartAndOutcome() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        true,
                        "Recovery completed"
                )
        );

        engine.recover(createFailure(FailureType.CRASH));

        String startedId =
                firstEvent().metadata().get("recoveryId");

        String completedId =
                lastEvent().metadata().get("recoveryId");

        assertNotNull(startedId);

        assertFalse(startedId.isBlank());

        assertEquals(startedId, completedId);
    }

    @Test
    void shouldGenerateUniqueRecoveryIds() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        true,
                        "Recovery completed"
                )
        );

        engine.recover(createFailure(FailureType.CRASH));

        String firstId =
                firstEvent().metadata().get("recoveryId");

        eventStore.clear();

        engine.recover(createFailure(FailureType.CRASH));

        String secondId =
                firstEvent().metadata().get("recoveryId");

        assertNotEquals(firstId, secondId);
    }

    @Test
    void shouldRecordRecoveryDuration() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        true,
                        "Recovery completed"
                )
        );

        engine.recover(createFailure(FailureType.CRASH));

        long nanos = Long.parseLong(
                lastEvent().metadata().get("durationNanos")
        );

        long millis = Long.parseLong(
                lastEvent().metadata().get("durationMillis")
        );

        assertTrue(nanos >= 0);

        assertEquals(
                nanos / 1_000_000,
                millis
        );
    }

    @Test
    void shouldPublishFailedRecoveryOutcome() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        RecoveryStatus.FAILED,
                        "Recovery failed"
                )
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertEquals(
                RecoveryStatus.FAILED,
                result.status()
        );

        assertEquals(
                PhoenixEventType.RECOVERY_FAILED,
                lastEvent().type()
        );

        assertEquals(
                EventSeverity.ERROR,
                lastEvent().severity()
        );
    }

    @Test
    void shouldPublishPendingVerificationOutcome() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        RecoveryStatus.PENDING_VERIFICATION,
                        "Awaiting verification"
                )
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );

        assertEquals(
                PhoenixEventType.RECOVERY_PENDING_VERIFICATION,
                lastEvent().type()
        );

        assertEquals(
                EventSeverity.WARN,
                lastEvent().severity()
        );
    }

    @Test
    void shouldLogMissingRecoveryStrategy() {

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertFalse(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_FAILED
                ),
                eventTypes()
        );

        assertEquals(
                "UNREGISTERED",
                lastEvent().metadata().get("strategy")
        );
    }

    @Test
    void shouldLogAndRethrowStrategyException() {

        IllegalStateException expected =
                new IllegalStateException(
                        "Unexpected recovery error"
                );

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> {
                    throw expected;
                }
        );

        IllegalStateException actual = assertThrows(
                IllegalStateException.class,
                () -> engine.recover(
                        createFailure(FailureType.CRASH)
                )
        );

        assertSame(expected, actual);

        assertEquals(
                PhoenixEventType.RECOVERY_FAILED,
                lastEvent().type()
        );

        assertEquals(
                IllegalStateException.class.getName(),
                lastEvent().metadata().get("exceptionType")
        );

        assertEquals(
                firstEvent().metadata().get("recoveryId"),
                lastEvent().metadata().get("recoveryId")
        );
    }

    @Test
    void shouldRejectAndLogNullRecoveryResult() {

        engine.registerStrategy(
                FailureType.CRASH,
                failure -> null
        );

        assertThrows(
                NullPointerException.class,
                () -> engine.recover(
                        createFailure(FailureType.CRASH)
                )
        );

        assertEquals(
                PhoenixEventType.RECOVERY_FAILED,
                lastEvent().type()
        );
    }

    @Test
    void shouldPublishVerifiedRestartTimeline() {

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        instance -> true,
                        createRunner(true),
                        publisher
                );

        engine.registerStrategy(
                FailureType.CRASH,
                strategy
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.HEALTHY,
                service.getStatus()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_RESTARTED,
                        PhoenixEventType.HEALTH_CHECK_SUCCEEDED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes()
        );

        assertEquals(
                "false",
                eventStore.snapshot()
                        .get(1)
                        .metadata()
                        .get("healthVerified")
        );
    }

    @Test
    void shouldNotPublishRestartEventWhenRestartRejected() {

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        instance -> false,
                        createRunner(true),
                        publisher
                );

        engine.registerStrategy(
                FailureType.CRASH,
                strategy
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertFalse(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_FAILED
                ),
                eventTypes()
        );
    }

    @Test
    void shouldPublishUnverifiedRestartTimeline() {

        RestartRecoveryStrategy strategy =
                new RestartRecoveryStrategy(
                        registry,
                        instance -> true,
                        createRunner(false),
                        publisher
                );

        engine.registerStrategy(
                FailureType.CRASH,
                strategy
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.CRASH)
                );

        assertEquals(
                RecoveryStatus.PENDING_VERIFICATION,
                result.status()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_RESTARTED,
                        PhoenixEventType.HEALTH_CHECK_FAILED,
                        PhoenixEventType.HEALTH_CHECK_FAILED,
                        PhoenixEventType.RECOVERY_PENDING_VERIFICATION
                ),
                eventTypes()
        );
    }

    @Test
    void shouldPublishIsolationTimeline() {

        engine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.TIMEOUT)
                );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_ISOLATED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes()
        );

        PhoenixEvent isolationEvent =
                eventStore.snapshot().get(1);

        assertEquals(
                "UNHEALTHY",
                isolationEvent.metadata().get("previousStatus")
        );

        assertEquals(
                "ISOLATED",
                isolationEvent.metadata().get("currentStatus")
        );
    }

    @Test
    void shouldNotDuplicateExistingIsolationEvent() {

        service.setStatus(ServiceStatus.ISOLATED);

        engine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.TIMEOUT)
                );

        assertTrue(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes()
        );
    }

    @Test
    void shouldPublishReroutingTimeline() {

        ServiceInstance alternative =
                new ServiceInstance(
                        "payment-2",
                        "payment",
                        "localhost",
                        8082
                );

        alternative.setStatus(ServiceStatus.HEALTHY);

        registry.register(alternative);

        eventStore.clear();

        InMemoryServiceRerouter rerouter =
                new InMemoryServiceRerouter(registry);

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        rerouter,
                        publisher
                );

        engine.registerStrategy(
                FailureType.NETWORK,
                strategy
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.NETWORK)
                );

        assertTrue(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_REROUTED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes()
        );

        assertEquals(
                "payment-2",
                eventStore.snapshot()
                        .get(1)
                        .metadata()
                        .get("alternativeServiceId")
        );

        assertSame(
                alternative,
                rerouter.resolveAlternative("payment-1")
                        .orElseThrow()
        );
    }

    @Test
    void shouldNotPublishReroutingEventWithoutAlternative() {

        ReroutingRecoveryStrategy strategy =
                new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        new InMemoryServiceRerouter(registry),
                        publisher
                );

        engine.registerStrategy(
                FailureType.NETWORK,
                strategy
        );

        RecoveryResult result =
                engine.recover(
                        createFailure(FailureType.NETWORK)
                );

        assertFalse(result.successful());

        assertEquals(
                List.of(
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.RECOVERY_FAILED
                ),
                eventTypes()
        );
    }

    @Test
    void shouldContinueRecoveryAfterListenerFailure() {

        publisher.subscribe(event -> {

            throw new IllegalStateException(
                    "Diagnostic listener failed"
            );
        });

        engine.registerStrategy(
                FailureType.TIMEOUT,
                new IsolationRecoveryStrategy(
                        registry,
                        publisher
                )
        );

        RecoveryResult result = assertDoesNotThrow(
                () -> engine.recover(
                        createFailure(FailureType.TIMEOUT)
                )
        );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertEquals(3, eventStore.size());

        assertEquals(
                3L,
                publisher.getListenerFailureCount()
        );
    }

    @Test
    void shouldPreserveOriginalRecoveryEngineConstructor() {

        RecoveryEngine originalEngine =
                new RecoveryEngine();

        originalEngine.registerStrategy(
                FailureType.CRASH,
                failure -> new RecoveryResult(
                        failure.getServiceId(),
                        true,
                        "Recovery completed"
                )
        );

        assertTrue(
                originalEngine.recover(
                        createFailure(FailureType.CRASH)
                ).successful()
        );

        assertEquals(0, eventStore.size());
    }

    @Test
    void shouldRejectNullEventPublishers() {

        assertThrows(
                NullPointerException.class,
                () -> new RecoveryEngine(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> new IsolationRecoveryStrategy(
                        registry,
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new RestartRecoveryStrategy(
                        registry,
                        instance -> true,
                        createRunner(true),
                        null
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new ReroutingRecoveryStrategy(
                        new HealthyInstanceSelector(registry),
                        new InMemoryServiceRerouter(registry),
                        null
                )
        );
    }
}
