# Distributed rate limiting

## From first principles

**Problem.** A per-replica limit doubles whenever a replica is added.

**Why GateFlow needs it.** Both local gateway ports must debit the same policy for the same verified client.

**Mechanism.** Stable identity plus policy makes a shared key. Send the decision to one authoritative Redis connection per request; the script has exclusive execution while updating that key.

**Analogy.** Two ticket booths consult the same seat ledger.

**Small example.** A 12-token bucket can accept twelve requests across both ports combined, even when clients alternate ports.

## In GateFlow

RedisTokenBucket constructs a key from namespace, route, algorithm, settings and identity, and maps denied results to retry timing.

Read [`src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java`](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java).

### Read the code line by line

1. [RedisTokenBucket.java:35](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L35) — ``String encodedIdentity = Base64.getUrlEncoder().withoutPadding()``. Use a bounded deterministic encoding for the verified identity.
2. [RedisTokenBucket.java:40](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L40) — ``String key = prefix + route.id() + ":" + quota.algorithm() + ":" + quota.capacity() + ":"``. Include policy settings to avoid mixing incompatible quota state during a rollout.
3. [GatewayHandler.java:85](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L85) — ``return error(429, "quota_exceeded", HttpHeaders.RETRY_AFTER,``. Translate denial into explicit HTTP backpressure.
4. [RedisTokenBucket.java:49](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L49) — ``.onErrorMap(ignored -> new Unavailable());``. Normalize backend failures to quota unavailable.

## Engineering implications

- **Data structures and algorithms.** Shared Redis key and Lua result type.
- **Time and space.** One quota round trip per attempted data request after auth, including cache hits.
- **Concurrency.** Serialize quota state at Redis rather than relying on an AtomicInteger local to one JVM.
- **Failure behavior.** Redis loss rejects; a timeout is ambiguous if the debit already committed.
- **Security.** Only verified identity is eligible as a per-client key. Keep the shared store private.
- **Alternative.** Use approximate per-node quotas when strict global totals are unnecessary.
- **Tradeoff.** Strict coordination costs a round trip and makes Redis part of readiness.

## Practice and interview

Run the smoke burst and calculate admissions across both ports.

**Question.** How does horizontal scale change the configured quota?

**Answer.** It doesn't multiply the quota because the same configuration and identity resolve to one authoritative Redis key.
