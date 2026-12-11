# Contributing to Phoenix

Thank you for your interest in contributing to Phoenix.

Phoenix is an open-source Java framework focused on distributed
systems reliability, automated recovery and transparent
self-healing mechanisms.

Contributions from developers, researchers and students
are welcome.

## Areas of Contribution

- Distributed systems reliability
- Failure detection and classification
- Automated recovery mechanisms
- Service monitoring and health checks
- Circuit breakers and retry mechanisms
- Performance optimisation
- Observability and diagnostics
- Testing and failure simulation
- Documentation and integration examples
- AI-assisted and adaptive recovery research

## Development Requirements

- Java 21 or later
- Apache Maven 3.9 or later
- Git
- IntelliJ IDEA or another Java-compatible IDE

## Getting Started

1. Fork the Phoenix repository.
2. Clone your fork.
3. Navigate to the project directory.
4. Build the project and run the automated tests.

git clone https://github.com/YOUR_USERNAME/phoenix-framework.git
cd phoenix-framework
mvn clean install

Replace YOUR_USERNAME with your GitHub username.

## Project Structure

- phoenix-core: Core framework implementation, including
  service registration, monitoring, failure detection,
  recovery, policies and resilience mechanisms.

- phoenix-demo-service: Demonstration services, controlled
  failure injection and automated recovery scenarios.

## Development Principles

Phoenix follows these engineering principles:

- Modular and maintainable architecture
- Separation of responsibilities
- Evidence-based recovery decisions
- Policy-driven behaviour
- Transparent operational diagnostics
- Controlled and reproducible experimentation
- Minimal unnecessary dependencies
- Backward compatibility where practical

## Coding Standards

- Follow standard Java naming conventions.
- Use meaningful class, method and variable names.
- Keep methods focused on a single responsibility.
- Prefer composition and dependency injection where appropriate.
- Avoid unnecessary complexity.
- Consider thread safety in shared components.
- Handle exceptions explicitly and responsibly.
- Document public APIs and complex implementation decisions.
- Do not commit credentials, secrets or personal information.

## Branch Naming

Create a dedicated branch for each contribution.

Examples:

- feature/adaptive-monitoring
- fix/recovery-timeout
- test/circuit-breaker
- docs/integration-guide
- refactor/health-checker
- research/intelligent-classification

Avoid submitting unrelated changes in a single branch.

## Commit Messages

Use clear and descriptive commit messages.

Recommended prefixes:

- feat: New functionality
- fix: Bug fixes
- docs: Documentation changes
- test: Test additions or improvements
- refactor: Internal restructuring
- perf: Performance improvements
- build: Build configuration changes
- ci: Continuous integration changes
- research: Experimental research contributions

Example:

feat: introduce adaptive heartbeat monitoring

## Testing Requirements

All contributions must be appropriately tested.

Run the complete test suite before submitting changes:

mvn clean install

Testing should consider:

- Normal system behaviour
- Invalid inputs and exceptional conditions
- Concurrent operations
- Service unavailability
- Network disruptions
- Recovery strategy execution
- Regression scenarios

New functionality should include relevant automated tests.

Changes to monitoring or recovery mechanisms should also
be evaluated using controlled failure scenarios.

## Reporting Bugs

Open a GitHub issue and include:

- A clear description of the problem
- Phoenix version
- Java and Maven versions
- Operating system
- Steps to reproduce
- Expected behaviour
- Actual behaviour
- Relevant logs or error messages

Remove sensitive information before submitting logs.

## Proposing Features

Before implementing a substantial feature, open a GitHub
issue describing:

- The problem being addressed
- The proposed solution
- Expected benefits
- Architectural implications
- Potential limitations
- Testing and validation approach

This helps maintain consistency with the framework's
technical direction.

## Pull Request Guidelines

Before submitting a pull request:

1. Synchronise your branch with the latest upstream changes.
2. Ensure the project builds successfully.
3. Run all applicable automated tests.
4. Update relevant documentation.
5. Review your changes for unnecessary modifications.
6. Provide a clear description of the contribution.

Pull requests should explain the problem, implementation
approach, testing performed and known limitations.

Substantial architectural changes should be discussed
before implementation.

## Research Contributions

Phoenix welcomes research-oriented contributions in:

- Autonomic computing
- Distributed systems resilience
- Adaptive failure detection
- Intelligent recovery policies
- Predictive reliability engineering
- AI-assisted operational decision-making

Research contributions should clearly document their
hypotheses, methodology, assumptions, evaluation metrics
and experimental limitations.

Experimental findings should be reproducible wherever
possible.

## Community Expectations

Contributors are expected to communicate respectfully,
provide constructive feedback and maintain a collaborative
technical environment.

## Security

Do not disclose exploitable security vulnerabilities
through public GitHub issues.

Contact the repository maintainer privately to discuss
responsible disclosure.

## Licensing

Phoenix is licensed under the Apache License 2.0.

Unless explicitly stated otherwise, contributions submitted
for inclusion in Phoenix are governed by the Apache
License 2.0.

See the LICENSE file for the complete terms.

## Maintainer

Saish Tiwari

GitHub: https://github.com/SaishTiwari

LinkedIn: https://www.linkedin.com/in/saishtiwari/

---

Phoenix — Building systems that can observe, reason and recover.