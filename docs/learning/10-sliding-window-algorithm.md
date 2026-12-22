# Exact sliding-window algorithm

## From first principles

**Problem.** Some policies need a limit on all accepted events in a recent interval.

**Why GateFlow needs it.** GateFlow offers an exact configurable alternative to token bucket bursts.

**Mechanism.** Store each admission by timestamp and remove entries at or before the lower bound. Check how many remain before inserting another event.

**Analogy.** A doorman checks how many entry stamps fall within the last minute.

**Small example.** With capacity two and a one-second window, events at 100 ms and 800 ms fill the window at 950 ms. At 1100 ms the first event ages out.

## In GateFlow

The Lua script implements (now minus window, now] with a bounded sorted set.

Read [`src/main/resources/lua/sliding-window.lua`](../../src/main/resources/lua/sliding-window.lua).

### Read the code line by line

1. [sliding-window.lua:6](../../src/main/resources/lua/sliding-window.lua#L6) — ``local latest = redis.call('ZREVRANGE', KEYS[1], 0, 0, 'WITHSCORES')``. Clamp a clock rollback using the latest stored admission.
2. [sliding-window.lua:9](../../src/main/resources/lua/sliding-window.lua#L9) — ``redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now - window)``. Delete events at or before the lower bound.
3. [sliding-window.lua:10](../../src/main/resources/lua/sliding-window.lua#L10) — ``if redis.call('ZCARD', KEYS[1]) >= capacity then``. Check exact retained cardinality.
4. [sliding-window.lua:15](../../src/main/resources/lua/sliding-window.lua#L15) — ``redis.call('ZADD', KEYS[1], now, ARGV[3])``. Record the admitted event using a unique member.
5. [sliding-window.lua:16](../../src/main/resources/lua/sliding-window.lua#L16) — ``redis.call('PEXPIRE', KEYS[1], now - wall_now + window)``. Set a finite expiry for inactive keys.

## Engineering implications

- **Data structures and algorithms.** Redis sorted set with millisecond scores and unique members.
- **Time and space.** Removal is O(log N + M), insertion O(log N); each bucket stores O(capacity) events.
- **Concurrency.** Equal timestamps still work because member IDs are unique and the script is atomic.
- **Failure behavior.** A deny leaves the event list unchanged. A Redis error surfaces as 503.
- **Security.** Capped capacity and windows bound individual-key storage.
- **Alternative.** Approximate with fixed-window counters or window interpolation.
- **Tradeoff.** Exact semantics cost more per identity and per admission than a bucket balance.

## Practice and interview

Read the fixture for the inclusive cutoff removal and calculate the earliest retry.

**Question.** Why not use the timestamp alone as the sorted-set member?

**Answer.** Concurrent admissions in the same millisecond would overwrite one another.
