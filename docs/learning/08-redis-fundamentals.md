# Redis fundamentals

## From first principles

**Problem.** Quota checks need shared low-latency state that multiple replicas can update atomically.

**Why GateFlow needs it.** Local counters would let every replica spend a separate budget.

**Mechanism.** Redis orders execution on the authoritative node. Hashes hold fields, sorted sets index scores, and expiring keys bound inactive state.

**Analogy.** Multiple cash registers read and update the same store inventory.

**Small example.** A Redis quota entry can disappear once there is no remaining historical deficit.

## In GateFlow

The project uses a reactive Redis template and loads Lua scripts from the classpath. Redis runs privately in Compose.

Read [`src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java`](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java), [`src/main/resources/lua/token-bucket.lua`](../../src/main/resources/lua/token-bucket.lua), [`src/main/resources/lua/sliding-window.lua`](../../src/main/resources/lua/sliding-window.lua).

### Read the code line by line

1. [RedisTokenBucket.java:21](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L21) — ``private static final RedisScript<Long> BUCKET = RedisScript.of(new ClassPathResource("lua/token-bucket.lua"), Long.class);``. Associate each quota policy with a fixed trusted script.
2. [RedisTokenBucket.java:45](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L45) — ``return redis.execute(sliding ? WINDOW : BUCKET, List.of(key), arguments)``. Supply one key and bounded arguments.
3. [token-bucket.lua:7](../../src/main/resources/lua/token-bucket.lua#L7) — ``local state = redis.call('HMGET', KEYS[1], 'tokens', 'updated_ms')``. Read balance and update time together within the script.
4. [sliding-window.lua:16](../../src/main/resources/lua/sliding-window.lua#L16) — ``redis.call('PEXPIRE', KEYS[1], now - wall_now + window)``. Expire quota history after its validity window.

## Engineering implications

- **Data structures and algorithms.** Redis hashes and sorted sets with per-key expiry.
- **Time and space.** Bucket is O(1) per identity and window work depends on retained events.
- **Concurrency.** Lua serializes competing decisions at the server, while gateway calls remain concurrent.
- **Failure behavior.** A Redis restart resets the demo’s ephemeral quota history.
- **Security.** Redis has no public data-plane listener; fixed scripts receive validated inputs.
- **Alternative.** Use an application database transaction or a dedicated quota service.
- **Tradeoff.** Redis provides a short hot-path round trip but becomes an availability dependency.

## Practice and interview

Find the Redis volume policy, then read the test for expiry in RedisTokenBucketIT.

**Question.** Why does deleting expired quota state not always violate the budget?

**Answer.** Each policy expires only when its stored deficit or history has aged out.
