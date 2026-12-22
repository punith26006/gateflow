# Circuit breaker

## From first principles

**Problem.** A failing upstream can consume connection slots and inflate tail latency for every retrying caller.

**Why GateFlow needs it.** GateFlow needs a local decision to skip peers with recent failures.

**Mechanism.** Closed circuits allow requests and track outcomes. Open circuits deny temporarily. Half-open mode admits a bounded probe to decide whether to close.

**Analogy.** An electrician opens a circuit after a fault and tests it before restoring normal traffic.

**Small example.** Several failed requests to one peer open its circuit; a successful recovery probe closes it.

## In GateFlow

Resilience4j wraps each actual attempt. GatewayMetrics exports the state, which is separate from direct HEAD probing.

Read [`src/main/java/com/gateflow/resilience/Upstream.java`](../../src/main/java/com/gateflow/resilience/Upstream.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java), [`src/main/java/com/gateflow/proxy/GatewayMetrics.java`](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java).

### Read the code line by line

1. [Upstream.java:12](../../src/main/java/com/gateflow/resilience/Upstream.java#L12) — ``private static final CircuitBreakerConfig BREAKER_CONFIG = CircuitBreakerConfig.custom()``. Construct the breaker policy used by a gateway replica.
2. [ProxyClient.java:99](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L99) — ``.transformDeferred(CircuitBreakerOperator.of(node.breaker()))``. Request permission before subscribing to the attempt.
3. [ProxyClient.java:109](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L109) — ``.onErrorResume(CallNotPermittedException.class, ignored -> {``. Treat an open gate as a candidate skip.
4. [GatewayMetrics.java:42](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java#L42) — ``Gauge.builder("gateflow.upstream.circuit.state", upstream, node -> switch (node.breaker().getState()) {``. Publish the local state independently of health probes.

## Engineering implications

- **Data structures and algorithms.** Library state machine, outcome window and one breaker per configured peer.
- **Time and space.** Constant-sized policy state per peer; candidate iteration stays bounded.
- **Concurrency.** State changes are handled by the thread-safe library and are replica-local.
- **Failure behavior.** A probe can respond while recent endpoint traffic still keeps the circuit open.
- **Security.** Outcome categories are bounded; raw failure strings and identities are absent from metrics.
- **Alternative.** Use active health alone, or a shared service registry with global ejection.
- **Tradeoff.** Recent application performance drives traffic, while direct HEAD signals help operators interpret it.

## Practice and interview

Run breaker transition tests and compare the dashboard’s circuit and probe columns.

**Question.** Does an open circuit spend an upstream attempt?

**Answer.** No transport is subscribed for an open circuit, so the gateway can skip to the next peer.
