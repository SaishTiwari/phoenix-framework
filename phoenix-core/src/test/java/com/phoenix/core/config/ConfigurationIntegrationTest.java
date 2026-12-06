
package com.phoenix.core.config;

import com.phoenix.core.event.*;
import com.phoenix.core.failure.FailureEvent;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.recovery.*;
import com.phoenix.core.registry.ServiceRegistry;
import com.phoenix.core.registry.ServiceInstance;
import com.phoenix.core.registry.ServiceStatus;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationIntegrationTest {

    @TempDir
    Path temporaryDirectory;

    private static final class TestEnvironment {

        private final PhoenixConfiguration configuration;

        private final InMemoryEventStore eventStore;

        private final CentralizedEventPublisher publisher;

        private final ServiceRegistry registry;

        private final InMemoryServiceRerouter rerouter;

        private final RecoveryEngine engine;

        private TestEnvironment(
                PhoenixConfiguration configuration) {

            this.configuration = configuration;

            ConfigurationValidator.validate(configuration);

            eventStore = new InMemoryEventStore(
                    configuration.logging()
                            .eventStoreCapacity()
            );

            publisher = new CentralizedEventPublisher(
                    eventStore
            );

            registry = new ServiceRegistry(publisher);

            rerouter = new InMemoryServiceRerouter(
                    registry
            );

            IsolationRecoveryStrategy isolation =
                    new IsolationRecoveryStrategy(
                            registry,
                            publisher
                    );

            ReroutingRecoveryStrategy rerouting =
                    new ReroutingRecoveryStrategy(
                            new HealthyInstanceSelector(registry),
                            rerouter,
                            publisher
                    );

            PolicyDrivenRecoveryStrategy dispatcher =
                    new PolicyDrivenRecoveryStrategy(
                            configuration.recoveryPolicy(),
                            configuration.serviceRecoveryPolicies(),
                            Map.of(
                                    RecoveryAction.ISOLATE,
                                    isolation,

                                    RecoveryAction.REROUTE,
                                    rerouting
                            )
                    );

            engine = new RecoveryEngine(publisher);

            for (FailureType type : FailureType.values()) {

                engine.registerStrategy(type, dispatcher);
            }
        }

        private ServiceInstance register(
                String serviceId,
                String serviceName,
                int port,
                ServiceStatus status) {

            ServiceInstance service =
                    new ServiceInstance(
                            serviceId,
                            serviceName,
                            "localhost",
                            port
                    );

            service.setStatus(status);

            registry.register(service);

            return service;
        }

        private RecoveryResult recover(
                String serviceId,
                FailureType type) {

            return engine.recover(
                    new FailureEvent(
                            serviceId,
                            type,
                            "Controlled integration failure"
                    )
            );
        }

        private boolean containsEvent(
                PhoenixEventType type,
                String serviceId) {

            return eventStore.snapshot()
                    .stream()
                    .anyMatch(event ->
                            event.type() == type
                                    && event.serviceId()
                                    .equals(serviceId)
                    );
        }
    }

    private Properties baseProperties() {

        Properties properties = new Properties();

        properties.setProperty(
                "recovery.strategy.CRASH",
                "ISOLATE"
        );

        return properties;
    }

    private TestEnvironment environment(
            Properties properties) {

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(properties);

        return new TestEnvironment(configuration);
    }

    @Test
    void shouldApplyConfiguredIsolationPolicy() {

        TestEnvironment environment =
                environment(baseProperties());

        ServiceInstance service =
                environment.register(
                        "payment-1",
                        "payment",
                        8081,
                        ServiceStatus.UNHEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.CRASH
                );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                service.getStatus()
        );

        assertTrue(
                environment.containsEvent(
                        PhoenixEventType.SERVICE_ISOLATED,
                        "payment-1"
                )
        );

        assertTrue(
                environment.containsEvent(
                        PhoenixEventType.RECOVERY_SUCCEEDED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldApplyConfiguredReroutingPolicy() {

        TestEnvironment environment =
                environment(baseProperties());

        environment.register(
                "payment-1",
                "payment",
                8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance backup =
                environment.register(
                        "payment-2",
                        "payment",
                        8082,
                        ServiceStatus.HEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.NETWORK
                );

        assertTrue(result.successful());

        assertSame(
                backup,
                environment.rerouter
                        .resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertTrue(
                environment.containsEvent(
                        PhoenixEventType.SERVICE_REROUTED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldApplyServiceSpecificOverride() {

        Properties properties = baseProperties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "REROUTE"
        );

        TestEnvironment environment =
                environment(properties);

        ServiceInstance primary =
                environment.register(
                        "payment-1",
                        "payment",
                        8081,
                        ServiceStatus.UNHEALTHY
                );

        ServiceInstance backup =
                environment.register(
                        "payment-2",
                        "payment",
                        8082,
                        ServiceStatus.HEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.TIMEOUT
                );

        assertTrue(result.successful());

        assertSame(
                backup,
                environment.rerouter
                        .resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                ServiceStatus.UNHEALTHY,
                primary.getStatus()
        );

        assertFalse(
                environment.containsEvent(
                        PhoenixEventType.SERVICE_ISOLATED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldPreserveGlobalPolicyForOtherServices() {

        Properties properties = baseProperties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.TIMEOUT",
                "REROUTE"
        );

        TestEnvironment environment =
                environment(properties);

        ServiceInstance inventory =
                environment.register(
                        "inventory-1",
                        "inventory",
                        8083,
                        ServiceStatus.UNHEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "inventory-1",
                        FailureType.TIMEOUT
                );

        assertTrue(result.successful());

        assertEquals(
                ServiceStatus.ISOLATED,
                inventory.getStatus()
        );
    }

    @Test
    void shouldRespectDisabledRecoveryPolicy() {

        Properties properties = baseProperties();

        properties.setProperty(
                "service.payment-1.recovery.strategy.CRASH",
                "NONE"
        );

        TestEnvironment environment =
                environment(properties);

        ServiceInstance service =
                environment.register(
                        "payment-1",
                        "payment",
                        8081,
                        ServiceStatus.UNHEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.CRASH
                );

        assertFalse(result.successful());

        assertEquals(
                ServiceStatus.UNHEALTHY,
                service.getStatus()
        );

        assertFalse(
                environment.containsEvent(
                        PhoenixEventType.SERVICE_ISOLATED,
                        "payment-1"
                )
        );

        assertTrue(
                result.message()
                        .contains("disabled by policy")
        );
    }

    @Test
    void shouldReportFailureWhenNoHealthyAlternativeExists() {

        TestEnvironment environment =
                environment(baseProperties());

        environment.register(
                "payment-1",
                "payment",
                8081,
                ServiceStatus.UNHEALTHY
        );

        environment.register(
                "payment-2",
                "payment",
                8082,
                ServiceStatus.UNHEALTHY
        );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.NETWORK
                );

        assertFalse(result.successful());

        assertTrue(
                environment.rerouter
                        .resolveAlternative("payment-1")
                        .isEmpty()
        );

        assertTrue(
                environment.containsEvent(
                        PhoenixEventType.RECOVERY_FAILED,
                        "payment-1"
                )
        );
    }

    @Test
    void shouldApplyConfiguredEventStoreCapacity() {

        Properties properties = baseProperties();

        properties.setProperty(
                "logging.eventStoreCapacity",
                "3"
        );

        TestEnvironment environment =
                environment(properties);

        for (int i = 1; i <= 5; i++) {

            environment.register(
                    "service-" + i,
                    "service",
                    8080 + i,
                    ServiceStatus.HEALTHY
            );
        }

        assertEquals(
                3,
                environment.eventStore.size()
        );

        assertEquals(
                2,
                environment.eventStore
                        .getEvictedEventCount()
        );

        assertEquals(
                "service-3",
                environment.eventStore
                        .snapshot()
                        .getFirst()
                        .serviceId()
        );
    }

    @Test
    void shouldLoadExternalFileAndExecuteRecovery()
            throws IOException {

        Path file = temporaryDirectory.resolve(
                "phoenix.properties"
        );

        Files.writeString(file, """
                recovery.strategy.CRASH=ISOLATE
                recovery.strategy.TIMEOUT=ISOLATE
                service.payment-1.recovery.strategy.TIMEOUT=REROUTE
                logging.eventStoreCapacity=100
                """);

        PhoenixConfiguration configuration =
                new ConfigurationLoader().load(file);

        TestEnvironment environment =
                new TestEnvironment(configuration);

        environment.register(
                "payment-1",
                "payment",
                8081,
                ServiceStatus.UNHEALTHY
        );

        ServiceInstance backup =
                environment.register(
                        "payment-2",
                        "payment",
                        8082,
                        ServiceStatus.HEALTHY
                );

        RecoveryResult result =
                environment.recover(
                        "payment-1",
                        FailureType.TIMEOUT
                );

        assertTrue(result.successful());

        assertSame(
                backup,
                environment.rerouter
                        .resolveAlternative("payment-1")
                        .orElseThrow()
        );

        assertEquals(
                100,
                environment.eventStore.getCapacity()
        );
    }

    @Test
    void shouldRejectConfigurationWithUnavailableStrategy() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TestEnvironment(
                        PhoenixConfiguration.defaults()
                )
        );
    }

    @Test
    void shouldRecordCompleteRecoveryEventSequence() {

        TestEnvironment environment =
                environment(baseProperties());

        environment.register(
                "payment-1",
                "payment",
                8081,
                ServiceStatus.UNHEALTHY
        );

        assertTrue(
                environment.recover(
                        "payment-1",
                        FailureType.TIMEOUT
                ).successful()
        );

        var eventTypes =
                environment.eventStore.snapshot()
                        .stream()
                        .map(PhoenixEvent::type)
                        .toList();

        assertEquals(
                java.util.List.of(
                        PhoenixEventType.SERVICE_REGISTERED,
                        PhoenixEventType.RECOVERY_STARTED,
                        PhoenixEventType.SERVICE_ISOLATED,
                        PhoenixEventType.RECOVERY_SUCCEEDED
                ),
                eventTypes
        );
    }
}
