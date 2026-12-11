# Phoenix Framework

[![Phoenix CI](https://github.com/SaishTiwari/phoenix-framework/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/SaishTiwari/phoenix-framework/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.saishtiwari/phoenix-core)](https://central.sonatype.com/artifact/io.github.saishtiwari/phoenix-core)
![Java](https://img.shields.io/badge/Java-21-orange)
![Maven](https://img.shields.io/badge/Maven-3.9%2B-blue)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Release](https://img.shields.io/github/v/release/SaishTiwari/phoenix-framework?include_prereleases)](https://github.com/SaishTiwari/phoenix-framework/releases)

**A lightweight, policy-driven Java framework for transparent self-healing and automated fault recovery in distributed systems.**

Phoenix enables Java applications to detect service disruptions, classify failures, perform automated recovery and maintain operational resilience through configurable policies and transparent decision-making.

## Why Phoenix?

Distributed systems are inherently vulnerable to service crashes, network delays, dependency failures and cascading disruptions.

Detecting these conditions is only part of the challenge. Understanding when to intervene, selecting an appropriate recovery strategy and preventing further instability are equally important.

Phoenix brings these capabilities together within a modular Java framework, without requiring an entire orchestration platform.

## Features

- Dynamic service registration and lifecycle management
- Heartbeat monitoring and active HTTP health checks
- Automated failure detection and classification
- Automatic process restart
- Service isolation and traffic rerouting
- Circuit breaker protection
- Retry with exponential backoff
- Configurable recovery policies
- Structured event logging and recovery timelines
- Recovery suppression and operational diagnostics
- Controlled failure injection and resilience testing

## Architecture

For a detailed technical explanation of Phoenix's internal design, monitoring lifecycle, recovery mechanisms and architectural limitations, see the [Architecture Documentation](docs/ARCHITECTURE.md).

    Registered Services
            |
    Service Registry
            |
    Monitoring Engine
            |
    Failure Detection
            |
    Failure Classification
            |
    Recovery Policy Engine
            |
    Automated Recovery
      /      |      \
    Restart Isolate Reroute

    Supporting Components:
    - Circuit Breaker
    - Retry Engine
    - Event Management
    - Configuration Management

## Getting Started

### Requirements

- Java 21 or later
- Apache Maven 3.9+

### Installation from Maven Central

Phoenix is publicly available on
[Maven Central](https://central.sonatype.com/artifact/io.github.saishtiwari/phoenix-core).

Add the following dependency to your project's `pom.xml`:

```xml
<dependency>
    <groupId>io.github.saishtiwari</groupId>
    <artifactId>phoenix-core</artifactId>
    <version>1.0.1</version>
</dependency>
```

No additional repository configuration, manual JAR downloads
or local installation of Phoenix is required.

### Gradle

```groovy
implementation 'io.github.saishtiwari:phoenix-core:1.0.1'
```

### Quick Start

```java
import com.phoenix.core.PhoenixFramework;

public class Application {

    public static void main(String[] args) throws Exception {

        try (PhoenixFramework phoenix = new PhoenixFramework()) {

            phoenix.registerService(
                    "payment-1",
                    "payment-service",
                    "localhost",
                    8081
            );

            phoenix.recordHeartbeat("payment-1");

            String result = phoenix.executeResilient(
                    "payment-1",
                    () -> "Operation completed successfully",
                    exception -> true,
                    exception -> true
            );

            System.out.println(result);
        }
    }
}
```

This example demonstrates framework initialization,
service registration, heartbeat recording and resilient execution.
It does not require a running payment service.

For continuous monitoring of running services, call
`phoenix.start()` after registering your services.

For real operations, configure retry and failure predicates
according to the application's error handling and idempotency requirements.

### Building from Source

For contributors and developers who want to modify Phoenix
or run the distributed demonstration:

```bash
git clone https://github.com/SaishTiwari/phoenix-framework.git
cd phoenix-framework
mvn clean install
```

## Project Structure

    phoenix-framework/
    ├── phoenix-core/
    ├── phoenix-demo-service/
    ├── config/
    ├── pom.xml
    └── README.md

**phoenix-core:** The reusable framework containing monitoring, failure classification, recovery mechanisms and resilience components.

**phoenix-demo-service:** An independent distributed demonstration environment for experimenting with failure scenarios and recovery mechanisms.

## Demonstration

Run the complete automated demonstration from the repository root:

    java -cp "phoenix-core/target/phoenix-core-1.0.1.jar:phoenix-demo-service/target/phoenix-demo-service-1.0.1.jar" com.phoenix.demo.DemoScenarioApplication ALL

For Windows, replace the classpath separator `:` with `;`.

| Scenario | Capability |
|---|---|
| Baseline | Healthy distributed service operation |
| Crash Recovery | Automatic process restart |
| Network Rerouting | Traffic redirection to healthy replicas |
| Timeout Isolation | Isolation of unresponsive services |
| Retry | Recovery from transient request failures |
| Circuit Breaker | Prevention of repeated failing requests |

## Testing and Validation

| Metric | Result |
|---|---:|
| Core Framework Tests | 916 |
| Demonstration Tests | 141 |
| Total Automated Tests | 1,057 |
| Failed Tests | 0 |
| Controlled Scenarios Passed | 6/6 |

Phoenix has also been integrated into an independent Spring Boot commerce application, demonstrating automated failure detection, payment service failover and restoration of normal routing.

### Independent Maven Central Validation

Version 1.0.1 was published to Maven Central on December 10, 2026.

The published library was independently downloaded into a
fresh Maven repository, compiled into a standalone Java application
and successfully executed without access to the Phoenix source code.

Verified capabilities:

- External dependency resolution
- Framework initialization
- Service registration
- Heartbeat recording
- Resilient execution
- Runtime loading from the published Maven Central JAR

This integration smoke test complements the framework's
existing automated tests and controlled recovery experiments.

## Design Principles

- **Transparency:** Understand the evidence behind recovery decisions.
- **Modularity:** Extend and maintain individual resilience components.
- **Automation:** Reduce manual intervention during service disruptions.
- **Configurability:** Retain developer control over recovery behaviour.
- **Simplicity:** Avoid unnecessary infrastructure dependencies.

## Roadmap

- Adaptive failure detection
- AI-assisted failure classification
- Predictive and proactive recovery
- Parallel monitoring
- Distributed recovery coordination
- Persistent event storage
- Advanced observability integrations
- Large-scale performance benchmarking

## Project Status

Phoenix is a functional research and experimental framework with extensive automated testing and controlled runtime validation.

It is currently intended for development, research and experimentation rather than production-critical deployments.

## Contributions and Collaboration

Please read our [Contribution Guidelines](CONTRIBUTING.md) before submitting contributions.

Technical discussions, architectural suggestions, feedback and research collaborations are welcome.

If you are interested in distributed systems, reliability engineering, autonomic computing or intelligent self-healing architectures, feel free to open an issue or start a discussion.

## Author

**Saish Tiwari**

Software Engineer | Distributed Systems | Reliability Engineering

- GitHub: https://github.com/SaishTiwari
- LinkedIn: https://www.linkedin.com/in/saishtiwari/

---

**Phoenix — Building systems that can observe, reason and recover.**
