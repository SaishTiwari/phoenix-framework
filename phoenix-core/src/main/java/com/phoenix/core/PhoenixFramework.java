
package com.phoenix.core;

import com.phoenix.core.config.*;
import com.phoenix.core.event.*;
import com.phoenix.core.failure.AutomatedFailureDetector;
import com.phoenix.core.failure.FailureType;
import com.phoenix.core.monitoring.HeartbeatMonitor;
import com.phoenix.core.monitoring.MonitoringScheduler;
import com.phoenix.core.monitoring.MonitoringStatistics;
import com.phoenix.core.monitoring.health.ActiveHealthChecker;
import com.phoenix.core.monitoring.health.HttpHealthProbe;
import com.phoenix.core.process.*;
import com.phoenix.core.recovery.*;
import com.phoenix.core.registry.*;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreaker;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerRegistry;
import com.phoenix.core.resilience.circuitbreaker.CircuitBreakerState;
import com.phoenix.core.resilience.retry.RetryExecutor;
import com.phoenix.core.resilience.retry.ThreadRetryDelay;
import com.phoenix.core.resilience.ResilientExecutor;
import com.phoenix.core.routing.HealthyInstanceSelector;
import com.phoenix.core.routing.InMemoryServiceRerouter;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Predicate;

public final class PhoenixFramework
        implements AutoCloseable {

    private static final String FRAMEWORK_ID =
            "phoenix-framework";

    private static final Duration SHUTDOWN_TIMEOUT =
            Duration.ofSeconds(20);

    private final PhoenixConfiguration configuration;

    private final InMemoryEventStore eventStore;
    private final CentralizedEventPublisher eventPublisher;
    private final EventTimeline eventTimeline;

    private final ServiceRegistry serviceRegistry;
    private final ManagedProcessRegistry processRegistry;
    private final ProcessLifecycleManager processLifecycleManager;

    private final HeartbeatMonitor heartbeatMonitor;
    private final ActiveHealthChecker healthChecker;
    private final AutomatedFailureDetector failureDetector;
    private final MonitoringScheduler monitoringScheduler;

    private final HealthVerificationRunner verificationRunner;
    private final HealthyInstanceSelector instanceSelector;
    private final InMemoryServiceRerouter serviceRerouter;
    private final RecoveryEngine recoveryEngine;
    private final RecoveryTracker recoveryTracker;
    private final RecoveryCoordinator recoveryCoordinator;

    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final RetryExecutor retryExecutor;
    private final ResilientExecutor resilientExecutor;

    private volatile boolean closing;
    private volatile boolean shutdownCompleted;

    public PhoenixFramework() {

        this(PhoenixConfiguration.defaults());
    }

    public PhoenixFramework(
            PhoenixConfiguration configuration) {

        this.configuration =
                Objects.requireNonNull(configuration);

        ConfigurationValidator.validate(configuration);

        this.eventStore =
                new InMemoryEventStore(
                        configuration.logging()
                                .eventStoreCapacity()
                );

        this.eventPublisher =
                new CentralizedEventPublisher(eventStore);

        this.eventTimeline =
                new EventTimeline(eventStore);

        this.serviceRegistry =
                new ServiceRegistry(eventPublisher);

        this.processRegistry =
                new ManagedProcessRegistry();

        this.processLifecycleManager =
                new ProcessLifecycleManager(
                        processRegistry,
                        Duration.ofSeconds(5)
                );

        this.heartbeatMonitor =
                new HeartbeatMonitor(
                        serviceRegistry,
                        configuration.monitoring()
                                .heartbeatTimeout()
                                .toMillis(),
                        eventPublisher
                );

        this.healthChecker =
                new ActiveHealthChecker(
                        serviceRegistry,
                        new HttpHealthProbe(
                                configuration.monitoring()
                                        .healthCheckTimeout()
                        ),
                        eventPublisher
                );

        this.failureDetector =
                new AutomatedFailureDetector(
                        serviceRegistry,
                        heartbeatMonitor,
                        healthChecker,
                        processRegistry,
                        eventPublisher
                );

        this.verificationRunner =
                new HealthVerificationRunner(
                        healthChecker,
                        configuration.verification(),
                        new ThreadVerificationDelay()
                );

        this.instanceSelector =
                new HealthyInstanceSelector(serviceRegistry);

        this.serviceRerouter =
                new InMemoryServiceRerouter(serviceRegistry);

        this.recoveryEngine =
                new RecoveryEngine(eventPublisher);

        initializeRecoveryStrategies();

        this.recoveryTracker =
                new RecoveryTracker(
                        configuration.recovery()
                );

        this.recoveryCoordinator =
                new RecoveryCoordinator(
                        serviceRegistry,
                        recoveryEngine,
                        recoveryTracker,
                        new RecoverySuppressionPolicy(
                                configuration.recoveryPolicy(),
                                configuration.serviceRecoveryPolicies(),
                                serviceRerouter
                        )
                );

        this.circuitBreakerRegistry =
                new CircuitBreakerRegistry(
                        configuration.circuitBreaker(),
                        eventPublisher
                );

        this.retryExecutor =
                new RetryExecutor(
                        configuration.retry(),
                        new ThreadRetryDelay(),
                        eventPublisher
                );

        this.resilientExecutor =
                new ResilientExecutor(
                        circuitBreakerRegistry,
                        retryExecutor
                );

        this.monitoringScheduler =
                new MonitoringScheduler(
                        serviceRegistry,
                        failureDetector,
                        recoveryCoordinator,
                        configuration.monitoring()
                                .monitoringInterval()
                );

        publishConfigurationLoaded();
    }

    public static PhoenixFramework fromConfiguration(
            Path configurationPath)
            throws IOException {

        return new PhoenixFramework(
                new ConfigurationLoader()
                        .load(configurationPath)
        );
    }

    private void initializeRecoveryStrategies() {

        Map<RecoveryAction, RecoveryStrategy> strategies =
                new EnumMap<>(RecoveryAction.class);

        strategies.put(
                RecoveryAction.RESTART,
                new RestartRecoveryStrategy(
                        serviceRegistry,
                        new ProcessServiceRestarter(
                                processLifecycleManager
                        ),
                        verificationRunner,
                        eventPublisher
                )
        );

        strategies.put(
                RecoveryAction.ISOLATE,
                new IsolationRecoveryStrategy(
                        serviceRegistry,
                        eventPublisher
                )
        );

        strategies.put(
                RecoveryAction.REROUTE,
                new ReroutingRecoveryStrategy(
                        instanceSelector,
                        serviceRerouter,
                        eventPublisher
                )
        );

        PolicyDrivenRecoveryStrategy dispatcher =
                new PolicyDrivenRecoveryStrategy(
                        configuration.recoveryPolicy(),
                        configuration.serviceRecoveryPolicies(),
                        strategies
                );

        for (FailureType failureType
                : FailureType.values()) {

            recoveryEngine.registerStrategy(
                    failureType,
                    dispatcher
            );
        }
    }

    private void publishConfigurationLoaded() {

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.POLICY_LOADED,
                        EventSeverity.INFO,
                        FRAMEWORK_ID,
                        "Phoenix configuration initialized",
                        Map.of(
                                "heartbeatTimeoutMillis",
                                Long.toString(
                                        configuration.monitoring()
                                                .heartbeatTimeout()
                                                .toMillis()
                                ),

                                "monitoringIntervalMillis",
                                Long.toString(
                                        configuration.monitoring()
                                                .monitoringInterval()
                                                .toMillis()
                                ),

                                "recoveryCooldownMillis",
                                Long.toString(
                                        configuration.recovery()
                                                .cooldown()
                                                .toMillis()
                                ),

                                "circuitBreakerFailureThreshold",
                                Integer.toString(
                                        configuration.circuitBreaker()
                                                .failureThreshold()
                                ),

                                "retryMaxAttempts",
                                Integer.toString(
                                        configuration.retry()
                                                .maxAttempts()
                                ),

                                "eventStoreCapacity",
                                Integer.toString(
                                        configuration.logging()
                                                .eventStoreCapacity()
                                )
                        )
                )
        );
    }

    // Framework lifecycle

    public synchronized boolean start() {

        ensureOpen();

        if (!monitoringScheduler.start()) {

            return false;
        }

        eventPublisher.publish(
                PhoenixEvent.create(
                        PhoenixEventType.FRAMEWORK_STARTED,
                        EventSeverity.INFO,
                        FRAMEWORK_ID,
                        "Phoenix monitoring started",
                        Map.of(
                                "registeredServices",
                                Integer.toString(
                                        serviceRegistry.size()
                                ),

                                "monitoringIntervalMillis",
                                Long.toString(
                                        configuration.monitoring()
                                                .monitoringInterval()
                                                .toMillis()
                                )
                        )
                )
        );

        return true;
    }

    public boolean isRunning() {

        return !closing
                && monitoringScheduler.isRunning();
    }

    public boolean isClosed() {

        return closing
                || monitoringScheduler.isClosed();
    }

    public boolean isShutdownCompleted() {

        return shutdownCompleted;
    }

    @Override
    public synchronized void close() {

        if (shutdownCompleted) {

            return;
        }

        closing = true;

        boolean interrupted = Thread.interrupted();

        try {

            monitoringScheduler.close();

            boolean terminated = false;

            try {

                terminated =
                        monitoringScheduler.awaitTermination(
                                SHUTDOWN_TIMEOUT
                        );

            } catch (InterruptedException exception) {

                interrupted = true;
            }

            if (!terminated) {

                throw new IllegalStateException(
                        "Monitoring did not terminate; "
                                + "retry framework close"
                );
            }

            List<String> failedServices =
                    new ArrayList<>();

            for (ManagedProcess managedProcess
                    : processRegistry.getAllProcesses()) {

                String serviceId =
                        managedProcess.getServiceId();

                ServiceInstance service =
                        serviceRegistry.findById(serviceId);

                if (service != null) {

                    service.setStatus(
                            ServiceStatus.ISOLATED
                    );
                }

                if (!processLifecycleManager.stop(serviceId)) {

                    failedServices.add(serviceId);
                }

                if (Thread.interrupted()) {

                    interrupted = true;
                }
            }

            if (!failedServices.isEmpty()) {

                throw new IllegalStateException(
                        "Failed to stop managed services: "
                                + failedServices
                );
            }

            shutdownCompleted = true;

            eventPublisher.publish(
                    PhoenixEvent.create(
                            PhoenixEventType.FRAMEWORK_STOPPED,
                            EventSeverity.INFO,
                            FRAMEWORK_ID,
                            "Phoenix framework stopped",
                            Map.of(
                                    "shutdownCompleted", "true",

                                    "managedProcesses",
                                    Integer.toString(
                                            processRegistry.size()
                                    ),

                                    "completedMonitoringCycles",
                                    Long.toString(
                                            monitoringScheduler
                                                    .getCompletedCycles()
                                    )
                            )
                    )
            );

        } finally {

            if (interrupted) {

                Thread.currentThread().interrupt();
            }
        }
    }

    // Service management

    public synchronized boolean registerService(
            String serviceId,
            String serviceName,
            String host,
            int port) {

        ensureOpen();

        validateServiceArguments(
                serviceId,
                serviceName,
                host,
                port
        );

        if (serviceRegistry.findById(serviceId) != null
                || processRegistry.contains(serviceId)) {

            return false;
        }

        serviceRegistry.register(
                new ServiceInstance(
                        serviceId,
                        serviceName,
                        host,
                        port
                )
        );

        return true;
    }

    public synchronized boolean registerManagedService(
            String serviceId,
            String serviceName,
            String host,
            int port,
            ProcessConfiguration processConfiguration) {

        ensureOpen();

        validateServiceArguments(
                serviceId,
                serviceName,
                host,
                port
        );

        Objects.requireNonNull(processConfiguration);

        if (serviceRegistry.findById(serviceId) != null
                || processRegistry.contains(serviceId)) {

            return false;
        }

        ServiceInstance service =
                new ServiceInstance(
                        serviceId,
                        serviceName,
                        host,
                        port
                );

        service.setStatus(ServiceStatus.ISOLATED);

        if (!processRegistry.register(
                serviceId,
                processConfiguration)) {

            return false;
        }

        serviceRegistry.register(service);

        return true;
    }

    public synchronized boolean deregisterService(
            String serviceId) {

        ensureOpen();

        validateServiceId(serviceId);

        return recoveryCoordinator.executeLifecycleOperation(
                serviceId,
                () -> {

                    ServiceInstance service =
                            serviceRegistry.findById(serviceId);

                    if (service == null) {

                        return false;
                    }

                    service.setStatus(ServiceStatus.ISOLATED);

                    if (processRegistry.contains(serviceId)) {

                        if (!processLifecycleManager.stop(
                                serviceId)) {

                            return false;
                        }

                        if (!processRegistry.deregister(
                                serviceId)) {

                            return false;
                        }
                    }

                    serviceRerouter.clearRoute(serviceId);

                    return serviceRegistry.deregister(
                            serviceId
                    ) != null;
                }
        );
    }

    public synchronized boolean startManagedService(
            String serviceId) {

        ensureOpen();

        validateServiceId(serviceId);

        return recoveryCoordinator.executeLifecycleOperation(
                serviceId,
                () -> {

                    ServiceInstance service =
                            serviceRegistry.findById(serviceId);

                    if (service == null
                            || !processRegistry.contains(
                            serviceId)) {

                        return false;
                    }

                    service.setStatus(ServiceStatus.ISOLATED);

                    if (!processLifecycleManager.start(
                            serviceId)) {

                        return false;
                    }

                    service.setStatus(ServiceStatus.UNKNOWN);

                    return true;
                }
        );
    }

    public synchronized boolean stopManagedService(
            String serviceId) {

        ensureOpen();

        validateServiceId(serviceId);

        return recoveryCoordinator.executeLifecycleOperation(
                serviceId,
                () -> {

                    ServiceInstance service =
                            serviceRegistry.findById(serviceId);

                    if (service == null
                            || !processRegistry.contains(
                            serviceId)) {

                        return false;
                    }

                    service.setStatus(ServiceStatus.ISOLATED);

                    return processLifecycleManager.stop(
                            serviceId
                    );
                }
        );
    }

    public synchronized boolean recordHeartbeat(
            String serviceId) {

        ensureOpen();

        validateServiceId(serviceId);

        return heartbeatMonitor.recordHeartbeat(serviceId);
    }

    public synchronized Optional<ServiceStatus>
    getServiceStatus(String serviceId) {

        validateServiceId(serviceId);

        return Optional.ofNullable(
                serviceRegistry.findById(serviceId)
        ).map(ServiceInstance::getStatus);
    }

    public synchronized Optional<ServiceInformation>
    getServiceInformation(String serviceId) {

        validateServiceId(serviceId);

        return Optional.ofNullable(
                serviceRegistry.findById(serviceId)
        ).map(this::createServiceInformation);
    }

    public synchronized List<ServiceInformation>
    getRegisteredServices() {

        return serviceRegistry.getAllServices()
                .stream()
                .map(this::createServiceInformation)
                .sorted(
                        Comparator.comparing(
                                ServiceInformation::serviceId
                        )
                )
                .toList();
    }

    public synchronized int getRegisteredServiceCount() {

        return serviceRegistry.size();
    }

    // Public resilience API

    public <T> T executeResilient(
            String serviceId,
            Callable<T> operation,
            Predicate<Exception> retryCondition,
            Predicate<Exception> failureCondition)
            throws Exception {

        ensureOpen();

        validateServiceId(serviceId);

        Objects.requireNonNull(operation);
        Objects.requireNonNull(retryCondition);
        Objects.requireNonNull(failureCondition);

        ServiceInstance service =
                serviceRegistry.findById(serviceId);

        if (service == null) {

            throw new IllegalArgumentException(
                    "Service is not registered: "
                            + serviceId
            );
        }

        return resilientExecutor.execute(
                serviceId,
                () -> {

                    ensureOpen();

                    if (serviceRegistry.findById(serviceId)
                            != service) {

                        throw new IllegalStateException(
                                "Service registration changed: "
                                        + serviceId
                        );
                    }

                    if (service.getStatus()
                            == ServiceStatus.ISOLATED) {

                        throw new IllegalStateException(
                                "Service is isolated: "
                                        + serviceId
                        );
                    }

                    return operation.call();
                },

                exception ->
                        !isClosed()
                                && serviceRegistry.findById(
                                serviceId
                        ) == service
                                && service.getStatus()
                                != ServiceStatus.ISOLATED
                                && retryCondition.test(exception),

                exception ->
                        !isClosed()
                                && serviceRegistry.findById(
                                serviceId
                        ) == service
                                && service.getStatus()
                                != ServiceStatus.ISOLATED
                                && failureCondition.test(exception)
        );
    }

    public Optional<CircuitBreakerState>
    getCircuitBreakerState(String serviceId) {

        validateServiceId(serviceId);

        return circuitBreakerRegistry.findById(serviceId)
                .map(CircuitBreaker::getState);
    }

    public int getConsecutiveFailures(
            String serviceId) {

        validateServiceId(serviceId);

        return circuitBreakerRegistry.findById(serviceId)
                .map(CircuitBreaker::getConsecutiveFailures)
                .orElse(0);
    }

    // Public routing API

    public Optional<ServiceInformation> resolveAlternative(
            String serviceId) {

        validateServiceId(serviceId);

        return serviceRerouter.resolveAlternative(serviceId)
                .map(this::createServiceInformation);
    }

    // Public recovery diagnostics

    public RecoveryStatistics getRecoveryStatistics(
            String serviceId) {

        validateServiceId(serviceId);

        return recoveryCoordinator.getStatistics(serviceId);
    }

    public boolean isRecoveryInProgress(
            String serviceId) {

        validateServiceId(serviceId);

        return recoveryCoordinator.isRecoveryInProgress(
                serviceId
        );
    }

    public int getActiveRecoveryCount() {

        return recoveryCoordinator.getActiveRecoveryCount();
    }

    public long getSuppressedRecoveryCount() {

        return recoveryCoordinator
                .getSuppressedRecoveryCount();
    }

    public boolean isRecoveryInCooldown(
            String serviceId) {

        validateServiceId(serviceId);

        return recoveryTracker.isInCooldown(serviceId);
    }

    public int getTrackedRecoveryServiceCount() {

        return recoveryTracker.getTrackedServiceCount();
    }

    // Public monitoring diagnostics

    public long getCompletedMonitoringCycles() {

        return monitoringScheduler.getCompletedCycles();
    }

    public MonitoringStatistics getMonitoringStatistics() {

        return new MonitoringStatistics(
                monitoringScheduler.getCompletedCycles(),
                monitoringScheduler.getProcessedServices(),
                monitoringScheduler.getDetectedFailures(),
                monitoringScheduler.getProcessingErrors(),
                monitoringScheduler.getSkippedCycles(),
                isRunning(),
                monitoringScheduler.isCycleInProgress()
        );
    }

    // Event diagnostics

    public PhoenixConfiguration getConfiguration() {

        return configuration;
    }

    public EventTimeline getEventTimeline() {

        return eventTimeline;
    }

    public long getEvictedEventCount() {

        return eventStore.getEvictedEventCount();
    }

    // Internal helpers

    private ServiceInformation createServiceInformation(
            ServiceInstance service) {

        Optional<ManagedProcess> managedProcess =
                processRegistry.findById(
                        service.getServiceId()
                );

        return new ServiceInformation(
                service.getServiceId(),
                service.getServiceName(),
                service.getHost(),
                service.getPort(),
                service.getStatus(),
                service.getLastHeartbeat(),
                managedProcess.isPresent(),
                managedProcess.map(
                        ManagedProcess::isRunning
                ).orElse(false)
        );
    }

    private void validateServiceArguments(
            String serviceId,
            String serviceName,
            String host,
            int port) {

        validateServiceId(serviceId);

        Objects.requireNonNull(serviceName);
        Objects.requireNonNull(host);

        if (serviceName.isBlank()) {

            throw new IllegalArgumentException(
                    "Service name must not be blank"
            );
        }

        if (host.isBlank()) {

            throw new IllegalArgumentException(
                    "Service host must not be blank"
            );
        }

        if (port < 1 || port > 65535) {

            throw new IllegalArgumentException(
                    "Service port must be between 1 and 65535"
            );
        }
    }

    private void validateServiceId(String serviceId) {

        Objects.requireNonNull(serviceId);

        if (serviceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Service ID must not be blank"
            );
        }

        if (FRAMEWORK_ID.equals(serviceId)) {

            throw new IllegalArgumentException(
                    "Service ID is reserved by Phoenix"
            );
        }
    }

    private void ensureOpen() {

        if (isClosed()) {

            throw new IllegalStateException(
                    "Phoenix framework is closed"
            );
        }
    }
}
