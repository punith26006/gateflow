# Concurrency and thread safety

## From first principles

**Problem.** Simultaneous requests can race on cursors, quotas and mutable policy.

**Why GateFlow needs it.** GateFlow should enforce invariants at the correct scope.

**Mechanism.** Atomics protect local memory; shared invariants need a serialized operation in Redis or PostgreSQL.

**Analogy.** Each cashier owns their queue display but all share one inventory record.

**Small example.** An AtomicInteger advances round robin on each JVM. A SQL update arbitrates writes from both JVMs.

## In GateFlow

Use atomic snapshots and counters, conditional DB writes and Lua transitions.

Read [`src/main/java/com/gateflow/balance/RoundRobin.java`](../../src/main/java/com/gateflow/balance/RoundRobin.java), [`src/main/java/com/gateflow/routing/RouteTable.java`](../../src/main/java/com/gateflow/routing/RouteTable.java), [`src/main/java/com/gateflow/proxy/AdmissionFilter.java`](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java), [`src/main/java/com/gateflow/control/RouteStore.java`](../../src/main/java/com/gateflow/control/RouteStore.java), [`src/main/resources/lua/token-bucket.lua`](../../src/main/resources/lua/token-bucket.lua).

### Read the code line by line

1. [RoundRobin.java:20](../../src/main/java/com/gateflow/balance/RoundRobin.java#L20) — ``int start = cursor.getAndUpdate(index -> (index + 1) % nodes.size());``. Avoid lost local cursor increments.
2. [RouteTable.java:33](../../src/main/java/com/gateflow/routing/RouteTable.java#L33) — ``active.getAndUpdate(previous -> revision > previous.revision() ? proposal : previous);``. Publish an immutable revision without rolling back.
3. [AdmissionFilter.java:33](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java#L33) — ``return Mono.defer(() -> chain.filter(exchange)).doFinally(ignored -> slots.release());``. Release the local permit on every terminal path.
4. [RouteStore.java:45](../../src/main/java/com/gateflow/control/RouteStore.java#L45) — ``+ "WHERE singleton AND revision = :expected RETURNING revision")``. Detect an actually committed update.
5. [token-bucket.lua:22](../../src/main/resources/lua/token-bucket.lua#L22) — ``redis.call('HSET', KEYS[1], 'tokens', tokens, 'updated_ms', updated)``. Store a balance and time within one script.

## Engineering implications

- **Data structures and algorithms.** Semaphore, atomic references, compare-and-swap and serialized scripts.
- **Time and space.** Bounded fast local operations; remote coordination costs network time.
- **Concurrency.** Concurrency exists on all replicas even with few event loops.
- **Failure behavior.** A timeout can hide a committed effect; fetch current state before retrying.
- **Security.** Never synchronize across untrusted data or allocate unbounded per-user metrics.
- **Alternative.** Distributed locks or a dedicated writer service.
- **Tradeoff.** Narrow atomic transitions cost less complexity than broad locking.

## Practice and interview

Identify three separate linearization points, one for cursor, one for quota and one for config.

**Question.** Why doesn't synchronized solve shared quota?

**Answer.** It protects JVM-local memory and cannot serialize another process.
