# Java and Spring Boot

## From first principles

**Problem.** A network program needs a reproducible runtime, type-safe configuration and a component lifecycle.

**Why GateFlow needs it.** The same gateway sources must start on the host and in Compose.

**Mechanism.** Java records describe route settings. Boot binds configuration, creates beans, and applies lifecycle hooks. Maven pins compile and test behavior.

**Analogy.** A workshop has a parts list and fixtures that assemble tools in a known order.

**Small example.** An environment variable supplies a service hostname while YAML supplies its default.

## In GateFlow

Maven targets Java 21. GatewayConfig validates configuration before the data-path beans subscribe.

Read [`pom.xml`](../../pom.xml), [`src/main/java/com/gateflow/GateFlowApplication.java`](../../src/main/java/com/gateflow/GateFlowApplication.java), [`src/main/java/com/gateflow/config/GatewayConfig.java`](../../src/main/java/com/gateflow/config/GatewayConfig.java), [`src/main/java/com/gateflow/proxy/UpstreamHealth.java`](../../src/main/java/com/gateflow/proxy/UpstreamHealth.java).

### Read the code line by line

1. [pom.xml:17](../../pom.xml#L17) — ``<java.version>21</java.version>``. The project targets Java 21.
2. [GateFlowApplication.java:8](../../src/main/java/com/gateflow/GateFlowApplication.java#L8) — ``@SpringBootApplication``. Boot discovers local components and starter configuration.
3. [GatewayConfig.java:16](../../src/main/java/com/gateflow/config/GatewayConfig.java#L16) — ``@ConfigurationProperties("gateflow")``. Bind operator values into typed configuration.
4. [UpstreamHealth.java:61](../../src/main/java/com/gateflow/proxy/UpstreamHealth.java#L61) — ``@PreDestroy``. Cancel background probes when the context stops.

## Engineering implications

- **Data structures and algorithms.** Records, enums, immutable lists, bean lifecycle.
- **Time and space.** Configuration binding is startup work. Hot reads reuse the prepared objects.
- **Concurrency.** Bean fields used concurrently must be immutable or explicitly synchronized.
- **Failure behavior.** An invalid startup configuration prevents the replica from claiming readiness.
- **Security.** Credentials come from ignored local state and environment interpolation.
- **Alternative.** Manually wire Reactor Netty and libraries without Boot.
- **Tradeoff.** Framework-managed wiring reduces setup but hides defaults worth testing.

## Practice and interview

Run the wrapper and find the release flag and active profile in build/startup evidence.

**Question.** Why validate configuration in a record constructor?

**Answer.** All construction paths share invariants before a route flows to the proxy.
