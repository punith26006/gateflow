# System design and scaling

## From first principles

**Problem.** Adding gateway replicas cannot erase shared bottlenecks.

**Why GateFlow needs it.** GateFlow illustrates local scale and the cost of shared quota correctness.

**Mechanism.** Scale independent processors horizontally and protect common dependencies with explicit limits and chosen consistency semantics.

**Analogy.** More checkout lanes help only until the shared payment terminal saturates.

**Small example.** A third gateway adds worker capacity but still uses the same Redis primary.

## In GateFlow

Read-only traffic uses immutable route snapshots. Quota is a remote hot path and management is a separate database path.

Read [`compose.yaml`](../../compose.yaml), [`src/main/java/com/gateflow/routing/RouteTable.java`](../../src/main/java/com/gateflow/routing/RouteTable.java), [`src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java`](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java).

### Read the code line by line

1. [compose.yaml:112](../../compose.yaml#L112) — ``gateway-b:``. Add the same runtime as a second replica.
2. [RouteTable.java:16](../../src/main/java/com/gateflow/routing/RouteTable.java#L16) — ``private final AtomicReference<Snapshot> active;``. Keep PostgreSQL off the read request path.
3. [RedisTokenBucket.java:30](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L30) — ``this.prefix = "gateflow:" + config.quotaNamespace() + ":quota:v2:";``. Choose one Redis namespace for shared policy.
4. [ProxyClient.java:189](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L189) — ``.pendingAcquireMaxCount(limits.maxInFlight())``. Cap local queueing.

## Engineering implications

- **Data structures and algorithms.** External authoritative state and bounded replica-local state.
- **Time and space.** Capacity depends on peak in-flight work, wait times, CPU and memory.
- **Concurrency.** Replicas scale independently while coordination remains shared.
- **Failure behavior.** This demo has no cross-host or multi-region evidence.
- **Security.** Larger deployments need TLS, IAM, network isolation and monitored dependencies.
- **Alternative.** Use independent cells or regional quotas with explicit coordination rules.
- **Tradeoff.** Strict global enforcement may involve cross-region latency.

## Practice and interview

Sketch two regions and select what should happen during a cross-region partition.

**Question.** Why may a third gateway fail to improve p99?

**Answer.** A shared dependency, connection queue or constrained upstream can still dominate the tail.
