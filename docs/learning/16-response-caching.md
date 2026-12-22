# Response caching

## From first principles

**Problem.** Equivalent public reads can waste upstream traffic and CPU.

**Why GateFlow needs it.** An explicitly public catalog-like endpoint benefits from repeated requests while quota remains enforced.

**Mechanism.** A cache indexes a validated representation key and serves it until bounded freshness expires.

**Analogy.** A library keeps the latest public timetable near the desk until the printed expiry.

**Small example.** Two equal public GETs with the same query and accepted representation can produce MISS then HIT.

## In GateFlow

ResponseCache is local Caffeine storage. It keys by active revision, route, raw target and the effective outbound representation selectors.

Read [`src/main/java/com/gateflow/proxy/ResponseCache.java`](../../src/main/java/com/gateflow/proxy/ResponseCache.java).

### Read the code line by line

1. [ResponseCache.java:24](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L24) — ``private static final List<String> BYPASS = List.of("Authorization", "Cookie", "X-API-Key", "Cache-Control",``. Credential, conditional and range requests bypass this cache.
2. [ResponseCache.java:42](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L42) — ``var key = key(revision, route, request);``. Tie the cached representation to the active route policy.
3. [ResponseCache.java:60](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L60) — ``HttpHeaders forwarded = request.headers();``. Match what the upstream actually saw.
4. [ResponseCache.java:45](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L45) — ``if (entry != null && now - entry.created() < entry.ttl()) {``. Use the monotonic clock for freshness.
5. [ResponseCache.java:82](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L82) — ``if (ttl != 0 || seconds == 0) {``. Reject ambiguous or zero max-age.

## Engineering implications

- **Data structures and algorithms.** Caffeine weighted cache and immutable representation key.
- **Time and space.** Expected lookup O(1); cache weighs body bytes plus fixed metadata estimate.
- **Concurrency.** Entries are safely shared across requests within a replica. Concurrent misses can duplicate upstream reads.
- **Failure behavior.** A cold replica misses. Old revisions age out, and failures are never inserted.
- **Security.** Exclude private data and unsupported variations; origin metadata must be accurate.
- **Alternative.** Use a shared HTTP cache with revalidation and stampede control.
- **Tradeoff.** Local lookups are fast, while hit rates differ by replica and broad revision changes invalidate entries.

## Practice and interview

Run the verified cache fixture, then compare the query and Vary keys in the implementation.

**Question.** Does cache HIT bypass the limiter?

**Answer.** No. GatewayHandler obtains the shared quota decision before asking the cache.
