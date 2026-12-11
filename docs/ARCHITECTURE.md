# Phoenix Framework — Technical Architecture

## 1. Overview

Phoenix is a lightweight, policy-driven Java framework for
transparent self-healing and automated fault recovery in
distributed systems.

It provides an infrastructure-level reliability layer that
monitors registered services, evaluates failure evidence,
selects recovery strategies and exposes operational diagnostics.

Phoenix is designed around five fundamental principles:

- Modularity
- Transparency
- Configurability
- Automated recovery
- Controlled and reproducible experimentation

## 2. Architectural Goals

Phoenix aims to:

- Detect service disruptions using multiple evidence sources.
- Distinguish observed failure conditions before intervention.
- Execute appropriate policy-driven recovery strategies.
- Prevent unnecessary or repeated recovery operations.
- Protect application requests from cascading disruptions.
- Expose the reasoning and outcomes of recovery decisions.

Phoenix does not attempt to replace a container orchestration
platform or provide a complete distributed infrastructure.

## 3. High-Level Architecture

```mermaid
flowchart TD
    APP[Host Java Application] --> API[PhoenixFramework API]

    API --> REG[Service Registry]
    API --> CONFIG[Configuration Management]
    API --> EXEC[Resilient Executor]

    REG --> MON[Monitoring Scheduler]

    MON --> DET[Automated Failure Detector]

    HB[Heartbeat Monitor] --> DET
    HTTP[Active HTTP Health Checker] --> DET
    PROC[Managed Process Registry] --> DET

    DET --> CLASS[Failure Classifier]
    CLASS --> COORD[Recovery Coordinator]

    CONFIG --> POLICY[Recovery Policies]
    COORD --> ENGINE[Recovery Engine]
    POLICY --> ENGINE

    ENGINE --> RESTART[Restart Strategy]
    ENGINE --> ISOLATE[Isolation Strategy]
    ENGINE --> REROUTE[Rerouting Strategy]

    EXEC --> RETRY[Retry Executor]
    RETRY --> CB[Circuit Breaker]

    DET --> EVENTS[Centralized Event Publisher]
    ENGINE --> EVENTS
    RETRY --> EVENTS
    CB --> EVENTS

    EVENTS --> STORE[In-Memory Event Store]
    STORE --> TIMELINE[Event Timeline and Diagnostics]
```

Phoenix separates service monitoring, failure analysis,
recovery execution and request-level resilience into
independent but cooperating components.

## 4. Project Structure

    phoenix-framework/
    |
    |-- phoenix-core/
    |   |-- src/main/java/com/phoenix/core/
    |   |-- src/test/
    |
    |-- phoenix-demo-service/
    |   |-- src/main/
    |   |-- src/test/
    |   |-- config/
    |
    |-- config/
    |-- docs/
    |-- pom.xml
    |-- README.md
    |-- CONTRIBUTING.md
    |-- LICENSE

### phoenix-core

The reusable framework library containing the monitoring,
registration, configuration, recovery, resilience and
diagnostic components.

### phoenix-demo-service

A distributed demonstration environment containing sample
services and controlled failure scenarios.

The demonstration module is separate from the reusable
framework implementation.

## 5. Core Components

| Component | Responsibility |
|---|---|
| PhoenixFramework | Public API and component lifecycle |
| ServiceRegistry | Service registration and state management |
| ManagedProcessRegistry | Managed process tracking |
| ProcessLifecycleManager | Local process lifecycle operations |
| HeartbeatMonitor | Heartbeat timeout evaluation |
| ActiveHealthChecker | Active service health assessment |
| HttpHealthProbe | HTTP-based health probing |
| AutomatedFailureDetector | Evaluation of failure evidence |
| FailureClassifier | Evidence-to-failure classification |
| MonitoringScheduler | Scheduled monitoring cycles |
| RecoveryCoordinator | Recovery coordination and suppression |
| RecoveryEngine | Recovery strategy execution |
| RecoveryTracker | Recovery statistics and cooldown tracking |
| PolicyDrivenRecoveryStrategy | Configuration-based action selection |
| HealthyInstanceSelector | Healthy alternative instance selection |
| InMemoryServiceRerouter | Alternative route management |
| CircuitBreakerRegistry | Service-specific circuit breakers |
| RetryExecutor | Bounded retry execution |
| ResilientExecutor | Combined retry and circuit breaker protection |
| CentralizedEventPublisher | Structured event publication |
| InMemoryEventStore | Bounded operational event storage |
| EventTimeline | Historical event queries and diagnostics |

## 6. Service Registration and Lifecycle

Each registered service is identified by:

- Unique service identifier
- Logical service name
- Host address
- Port
- Health status
- Last heartbeat information

Multiple instances may share the same logical service name.

For example:

    payment-1 -> payment
    payment-2 -> payment

This allows Phoenix to identify compatible service replicas.

Phoenix supports two service registration models:

### External Services

Services are started and managed outside Phoenix.

Phoenix monitors their availability and health but does
not directly own their operating system processes.

### Managed Services

Services are associated with a local process configuration.

Phoenix can start, stop and restart these processes through
its process lifecycle management components.

### Service States

```mermaid
stateDiagram-v2
    [*] --> UNKNOWN
    UNKNOWN --> HEALTHY: Successful health assessment
    UNKNOWN --> UNHEALTHY: Failure evidence
    HEALTHY --> UNHEALTHY: Failure evidence
    UNHEALTHY --> HEALTHY: Successful health assessment
    UNHEALTHY --> ISOLATED: Isolation strategy
```

This diagram represents common health-state transitions.

Managed services may initially be registered as ISOLATED
until explicitly started.

Isolation is a framework-level state and does not necessarily
terminate the underlying operating system process.

## 7. Monitoring Architecture

Phoenix combines three sources of operational evidence:

### 7.1 Heartbeat Monitoring

Registered services may provide heartbeat signals.

The heartbeat monitor evaluates elapsed time since the
last recorded heartbeat against a configured timeout.

An expired heartbeat alone does not necessarily establish
that the service has crashed.

### 7.2 Active Health Checking

Phoenix actively probes registered service health endpoints.

The HTTP health probe evaluates whether a service responds
successfully within the configured timeout.

A successful health probe can establish a healthy state
even when heartbeat information is stale.

### 7.3 Managed Process Monitoring

For managed services, Phoenix can inspect whether the
associated local process remains alive.

Confirmed process termination provides stronger evidence
of a crash than heartbeat or connectivity observations alone.

## 8. Failure Detection and Classification

Phoenix evaluates multiple observations before determining
the appropriate failure classification.

```mermaid
flowchart TD
    A[Evaluate registered service] --> B{Service eligible?}

    B -- No --> Z[Skip service]
    B -- Yes --> C{Managed process terminated?}

    C -- Yes --> D[Classify CRASH]
    C -- No --> E[Perform active health probe]

    E --> F{Still eligible?}
    F -- No --> Z
    F -- Yes --> G{Process terminated during probe?}

    G -- Yes --> D
    G -- No --> H{Health probe successful?}

    H -- Yes --> I[Mark HEALTHY]
    H -- No --> J{Heartbeat timed out?}

    J -- Yes --> K[Classify TIMEOUT]
    J -- No --> L[Classify NETWORK]

    D --> M[Publish failure events]
    K --> M
    L --> M

    M --> N[Recovery Coordinator]
```

### Evidence Classification

| Observed evidence | Classification |
|---|---|
| Managed process termination | CRASH |
| Failed health probe with expired heartbeat | TIMEOUT |
| Failed health probe without expired heartbeat | NETWORK |

The framework also supports DEPENDENCY and UNKNOWN
failure types within its policy model.

These classifications represent observed operational evidence.
They are not definitive diagnoses of the underlying root cause.

## 9. Recovery Architecture

Phoenix separates failure classification from the selection
and execution of recovery actions.

This separation allows recovery behaviour to be configured
without modifying the failure detection implementation.

### 9.1 Default Recovery Policies

| Failure classification | Default action |
|---|---|
| CRASH | RESTART |
| TIMEOUT | ISOLATE |
| NETWORK | REROUTE |
| DEPENDENCY | ISOLATE |
| UNKNOWN | NONE |

Service-specific policies can override global policies.

### 9.2 Recovery Decision Flow

```mermaid
flowchart TD
    A[Classified failure event] --> B[Recovery Coordinator]

    B --> C{Service eligible?}
    C -- No --> X[Reject recovery]

    C -- Yes --> D{Operation already active?}
    D -- Yes --> X

    D -- No --> E{Recovery suppression applies?}
    E -- Yes --> X

    E -- No --> F{Cooldown active?}
    F -- Yes --> X

    F -- No --> G[Recovery Engine]
    G --> H[Resolve configured policy]

    H --> I{Recovery action}

    I -- RESTART --> J[Restart managed process]
    I -- ISOLATE --> K[Isolate service]
    I -- REROUTE --> L[Select healthy replica]
    I -- NONE --> M[No recovery action]

    J --> N[Verify service health]
    N --> O[Recovery result]

    K --> O
    L --> O
    M --> O

    O --> P[Record recovery statistics and events]
```

### 9.3 Restart Strategy

The restart strategy attempts to restore a managed service
by restarting its associated process.

After restarting the process, Phoenix performs bounded
health verification before determining the recovery outcome.

Restart requires a valid managed process configuration.

### 9.4 Isolation Strategy

The isolation strategy changes the service state to ISOLATED.

This prevents the isolated instance from participating
in normal framework monitoring and recovery operations.

Isolation does not automatically enforce network-level
traffic blocking outside the framework.

### 9.5 Rerouting Strategy

The rerouting strategy identifies a healthy alternative
instance with the same logical service name.

An alternative route is recorded in the in-memory routing
table and can be resolved by the host application.

Phoenix does not operate as a transparent network proxy.

## 10. Service Rerouting and Failback

```mermaid
flowchart LR
    A[Host Application] --> B[Resolve service route]

    B --> C{Valid alternative route?}

    C -- No --> D[Primary service]
    C -- Yes --> E[Healthy alternative]

    F[Primary becomes healthy] --> G[Invalidate alternative route]
    G --> B
```

Example:

    Primary instance: payment-1
    Backup instance: payment-2

When payment-1 becomes unavailable, Phoenix may establish
an alternative route to payment-2.

Subsequent route resolutions can return payment-2 while
the alternative remains valid.

When payment-1 becomes healthy again, the alternative
route is invalidated during route resolution.

This enables failback to the primary instance.

Applications must integrate route resolution into their
request-handling logic to benefit from rerouting.

## 11. Circuit Breaker Architecture

Circuit breakers protect services from repeated requests
that are likely to fail.

Phoenix maintains circuit breakers associated with
service identifiers.

```mermaid
stateDiagram-v2
    [*] --> CLOSED

    CLOSED --> OPEN: Failure threshold reached
    OPEN --> HALF_OPEN: Open duration elapsed
    HALF_OPEN --> CLOSED: Successful trial
    HALF_OPEN --> OPEN: Failed trial
```

### CLOSED

Requests are permitted and qualifying failures are recorded.

### OPEN

Requests are rejected until the configured open duration
has elapsed.

### HALF_OPEN

A controlled trial determines whether normal request
execution can resume.

The circuit breaker implementation coordinates trial
permissions and guards against stale execution outcomes.

## 12. Retry Architecture

Phoenix supports bounded retries with exponential backoff.

Applications provide retry conditions that determine
which exceptions are eligible for another attempt.

```mermaid
flowchart TD
    A[Execute operation] --> B{Successful?}

    B -- Yes --> C[Return result]
    B -- No --> D{Retry eligible?}

    D -- No --> E[Propagate exception]
    D -- Yes --> F{Attempts remaining?}

    F -- No --> E
    F -- Yes --> G[Wait for backoff delay]

    G --> H[Increase bounded delay]
    H --> A
```

Retry behaviour is controlled by:

- Maximum attempts
- Initial delay
- Maximum delay
- Backoff multiplier
- Application-defined retry condition

The maximum attempt count includes the initial attempt.

Retries should be used carefully for operations that
are not inherently idempotent.

## 13. Combined Resilient Execution

Phoenix integrates retries and circuit breaker protection
through its ResilientExecutor.

```mermaid
flowchart TD
    A[Host application operation] --> B[ResilientExecutor]
    B --> C[RetryExecutor]
    C --> D[Acquire circuit breaker permission]

    D --> E{Permission granted?}
    E -- No --> F[Reject request]
    E -- Yes --> G[Execute application operation]

    G --> H{Successful?}
    H -- Yes --> I[Record success]
    H -- No --> J[Evaluate failure condition]

    J --> K[Update breaker when applicable]
    K --> L[Evaluate retry condition]

    L --> M{Retry permitted?}
    M -- Yes --> C
    M -- No --> N[Propagate exception]

    I --> O[Return result]
```

Each retry attempt passes through circuit breaker protection.

Circuit breaker rejection is not retried by the combined
resilient executor.

Applications independently define which exceptions should
trigger retries and which should count toward circuit
breaker failure thresholds.

## 14. Recovery Coordination and Suppression

Uncontrolled recovery operations can introduce additional
instability into distributed systems.

Phoenix addresses this through:

- Per-service recovery coordination
- Duplicate operation prevention
- Recovery cooldown periods
- Recovery outcome tracking
- Suppression when an existing alternative route remains valid

Recovery cooldowns reduce repeated intervention following
completed recovery attempts.

These mechanisms operate within a single Phoenix framework
instance and do not provide distributed consensus.

## 15. Configuration Architecture

Phoenix supports configuration using Java properties files.

Example configuration:

```properties
monitoring.heartbeatTimeoutMillis=15000
monitoring.intervalMillis=5000
monitoring.healthCheckTimeoutMillis=2000

recovery.verification.maxAttempts=5
recovery.verification.retryDelayMillis=1000
recovery.verification.timeoutMillis=15000

recovery.cooldownMillis=30000

circuitBreaker.failureThreshold=3
circuitBreaker.openDurationMillis=30000

retry.maxAttempts=3
retry.initialDelayMillis=100
retry.maxDelayMillis=2000
retry.multiplier=2

logging.eventStoreCapacity=10000

recovery.strategy.CRASH=RESTART
recovery.strategy.TIMEOUT=ISOLATE
recovery.strategy.NETWORK=REROUTE
recovery.strategy.DEPENDENCY=ISOLATE
recovery.strategy.UNKNOWN=NONE
```

### Service-Specific Policy Override

```properties
service.payment-1.recovery.strategy.TIMEOUT=RESTART
service.inventory-1.recovery.strategy.NETWORK=ISOLATE
```

Service-specific policies take precedence over the
corresponding global policies.

Configuration is loaded and validated when the framework
is initialized.

The current implementation does not provide dynamic
configuration hot reloading.

## 16. Event Management and Observability

Phoenix uses structured operational events to provide
visibility into monitoring and recovery decisions.

```mermaid
flowchart LR
    A[Monitoring] --> P[Event Publisher]
    B[Failure Detection] --> P
    C[Recovery Execution] --> P
    D[Retry Execution] --> P
    E[Circuit Breaker] --> P

    P --> S[Bounded In-Memory Event Store]

    S --> T[Event Timeline]
    S --> Q[Diagnostic Queries]
```

Events contain information such as:

- Unique event identifier
- Timestamp
- Event type
- Severity
- Service identifier
- Descriptive message
- Structured metadata

Recovery and retry operations provide correlation
information for reconstructing operational sequences.

The event store has a configurable capacity. Older
events are evicted when that capacity is exceeded.

This provides bounded memory usage but does not provide
durable audit storage.

## 17. Concurrency and Scheduling

Phoenix uses a single-threaded scheduled monitoring executor.

Monitoring cycles process registered services sequentially
using fixed-delay scheduling.

Additional mechanisms include:

- Concurrent service registration structures
- Concurrent route management
- Atomic monitoring statistics
- Prevention of overlapping monitoring cycles
- Per-service lifecycle and recovery coordination
- Synchronized circuit breaker state transitions
- Synchronized bounded event storage

Sequential monitoring simplifies recovery coordination
and operational reasoning.

However, slow health probes and recovery operations can
increase the time required to complete a monitoring cycle.

Parallel monitoring is a future development direction.

## 18. Framework Lifecycle

```mermaid
flowchart TD
    A[Initialize PhoenixFramework] --> B[Load and validate configuration]
    B --> C[Initialize framework components]
    C --> D[Register services]
    D --> E[Start monitoring]

    E --> F[Evaluate operational evidence]
    F --> G{Recovery required?}

    G -- Yes --> H[Coordinate and execute recovery]
    G -- No --> I[Continue monitoring]

    H --> I
    I --> F

    E --> J[Application requests shutdown]
    J --> K[Stop monitoring scheduler]
    K --> L[Stop managed processes]
    L --> M[Framework closed]
```

PhoenixFramework implements AutoCloseable to support
explicit lifecycle management and structured shutdown.

## 19. External Application Integration

Phoenix is designed to be embedded into Java applications
as a reusable framework library.

An independent Spring Boot commerce application has been
used to evaluate its integration capabilities.

```mermaid
flowchart TD
    CLIENT[Client] --> ORDER[Order Service]

    ORDER --> PHOENIX[Embedded Phoenix Framework]

    ORDER --> INVENTORY[Inventory Service]
    ORDER --> P1[Payment Instance 1]
    ORDER --> P2[Payment Instance 2]

    PHOENIX -. Health monitoring .-> INVENTORY
    PHOENIX -. Health monitoring .-> P1
    PHOENIX -. Health monitoring .-> P2

    PHOENIX --> ROUTE[Alternative Route Resolution]
    ROUTE --> ORDER
```

The commerce demonstration evaluates service monitoring,
payment service failover, resilient request execution
and restoration of normal routing.

Phoenix supplies the reliability mechanisms, while the
host application remains responsible for business logic,
HTTP communication and transaction semantics.

The commerce demonstration uses simulated payments and
is not a production payment-processing system.

## 20. Testing and Validation

Phoenix has been evaluated using automated tests and
controlled distributed service scenarios.

The initial release recorded:

| Validation area | Result |
|---|---:|
| Core framework tests | 916 |
| Demonstration module tests | 141 |
| Total automated tests | 1,057 |
| Test failures | 0 |
| Test errors | 0 |
| Skipped tests | 0 |
| Demonstration scenarios passed | 6/6 |

### Controlled Demonstration Scenarios

1. Baseline healthy service operation
2. Managed process crash recovery
3. Service rerouting
4. Heartbeat timeout isolation
5. Retry with exponential backoff
6. Circuit breaker protection and recovery

Run the automated tests using:

```bash
mvn clean install
```

Run the complete controlled demonstration from the
repository root after building:

```bash
java -cp "phoenix-core/target/phoenix-core-1.0.0-SNAPSHOT.jar:phoenix-demo-service/target/phoenix-demo-service-1.0.0-SNAPSHOT.jar" com.phoenix.demo.DemoScenarioApplication ALL
```

For Windows, replace the classpath separator with a semicolon.

Controlled demonstration results establish functional
behaviour under the evaluated conditions.

They do not establish production-level availability,
performance or scalability guarantees.

## 21. Architectural Trade-Offs and Limitations

| Design choice | Limitation |
|---|---|
| Embedded framework | Host application integration required |
| Centralized monitoring | Single-controller reliability concerns |
| Sequential health checks | Monitoring latency grows with workload |
| In-memory registry | State is not durable across restarts |
| In-memory event storage | Historical events can be evicted |
| Evidence-based classification | Root cause cannot always be established |
| Local process management | No remote infrastructure orchestration |
| Application-level routing | No transparent network interception |
| Configurable retry execution | No universal operation deadline |
| Exponential backoff | No randomized jitter in current implementation |
| Properties-based configuration | No dynamic policy hot reloading |

Phoenix is currently intended for development, research
and controlled experimentation.

## 22. Future Architectural Development

Potential areas of future development include:

- Parallel health monitoring
- Distributed monitoring coordination
- Persistent event storage
- Adaptive heartbeat thresholds
- Dynamic recovery policies
- Advanced observability integrations
- Retry jitter and deadline management
- Predictive service health assessment
- AI-assisted failure classification
- Intelligent recovery strategy selection
- Large-scale reliability and performance evaluation

These capabilities represent future research and
development directions rather than implemented features.

## 23. Research Direction

A central research question motivating Phoenix is:

How can a distributed system distinguish a service failure
from a temporary network delay before deciding to intervene?

Phoenix investigates this question through evidence-based
monitoring, configurable classification and controlled
recovery mechanisms.

The framework provides a foundation for experimenting with
more adaptive and intelligent approaches to distributed
systems reliability.

## 24. Technology Stack

| Technology | Purpose |
|---|---|
| Java 21 | Core implementation |
| Apache Maven | Build and dependency management |
| JUnit 5 | Automated testing |
| Java HTTP Client | Active HTTP health probing |
| Java Concurrency APIs | Scheduling and coordination |
| Java Process API | Managed service lifecycle |
| Java Properties | Framework configuration |
| Spring Boot | Independent commerce integration |

## 25. License

Phoenix is licensed under the Apache License 2.0.

See the [LICENSE](../LICENSE) file for the complete terms.

## 26. Maintainer

Saish Tiwari

Distributed Systems | Software Engineering | Reliability Engineering

- GitHub: https://github.com/SaishTiwari
- LinkedIn: https://www.linkedin.com/in/saishtiwari/

---

Phoenix — Building systems that can observe, reason and recover.