# Architecture decisions

## From first principles

**Problem.** Future contributors need to understand the conditions behind a design choice.

**Why GateFlow needs it.** GateFlow has deliberate choices about persistence, retries and state scope.

**Mechanism.** An ADR records a decision and the tradeoff, then points to implementation and evidence.

**Analogy.** A building plan labels the rationale for a load-bearing wall.

**Small example.** Document why published routes are versioned full documents rather than arbitrary mutable fields.

## In GateFlow

The two ADRs should be read with the code they govern.

Read [`src/main/java/com/gateflow/control/RouteStore.java`](../../src/main/java/com/gateflow/control/RouteStore.java), [`src/main/java/com/gateflow/routing/RouteTable.java`](../../src/main/java/com/gateflow/routing/RouteTable.java), [`src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java`](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java).

### Read the code line by line

1. [RouteStore.java:44](../../src/main/java/com/gateflow/control/RouteStore.java#L44) — ``return db.sql("UPDATE route_config SET revision = revision + 1, routes = :routes "``. Persist one bounded route document and its expected revision.
2. [RouteTable.java:33](../../src/main/java/com/gateflow/routing/RouteTable.java#L33) — ``active.getAndUpdate(previous -> revision > previous.revision() ? proposal : previous);``. Publish the replacement atomically.
3. [RedisTokenBucket.java:45](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L45) — ``return redis.execute(sliding ? WINDOW : BUCKET, List.of(key), arguments)``. Use Redis as the quota authority.
4. [ProxyClient.java:62](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L62) — ``.disableRetry(true);``. Keep retry budget explicit.

## Engineering implications

- **Data structures and algorithms.** Versioned document, atomic state and bounded attempt budget.
- **Time and space.** Admin writes validate bounded lists; data traffic reads local snapshots.
- **Concurrency.** Compare-and-swap and Lua each protect different shared invariants.
- **Failure behavior.** After a DB outage, the warm-state decision prioritizes availability over immediate freshness.
- **Security.** Restrict origins and administration separately.
- **Alternative.** Normalized DB rows, change streams and managed proxy filters.
- **Tradeoff.** One row and short polls are understandable with limited scale.

## Practice and interview

Write a one-page ADR comparing global and regional quota semantics.

**Question.** What is the major fail-closed tradeoff?

**Answer.** Redis becomes mandatory for quota decisions, while PostgreSQL can be temporarily absent for a warm replica.
