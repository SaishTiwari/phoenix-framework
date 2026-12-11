# Phoenix Framework

[![Phoenix CI](https://github.com/SaishTiwari/phoenix-framework/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/SaishTiwari/phoenix-framework/actions/workflows/ci.yml)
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

- Java 21
- Apache Maven 3.9+
- Git

### Installation

    git clone https://github.com/SaishTiwari/phoenix-framework.git
    cd phoenix-framework
    mvn clean install

### Maven Dependency

After installing Phoenix into your local Maven repository, add the following dependency to your application:

    <dependency>
        <groupId>com.phoenix</groupId>
        <artifactId>phoenix-core</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </dependency>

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

    java -cp "phoenix-core/target/phoenix-core-1.0.0-SNAPSHOT.jar:phoenix-demo-service/target/phoenix-demo-service-1.0.0-SNAPSHOT.jar" com.phoenix.demo.DemoScenarioApplication ALL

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
