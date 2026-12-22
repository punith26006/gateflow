# Architecture

```mermaid
flowchart LR
    C[Local clients] --> G1[Gateway A]
    C --> G2[Gateway B]
    G1 --> R[(Shared Redis quota)]
    G2 --> R
    G1 --> U1[Upstream A]
    G1 --> U2[Upstream B]
    G2 --> U1
    G2 --> U2
    O[Local scraper] --> M1[Gateway A management]
    O --> M2[Gateway B management]
    G1 -. metrics .-> M1
    G2 -. metrics .-> M2
```

## Routing and trust

The handling sequence is admission, target validation, route and method selection, authentication, quota debit, bounded body read, then proxying. Each route references named upstreams from the immutable startup allowlist. The gateway uses its configured scheme, host and port and attaches the validated raw path and raw query. It does not follow upstream redirects. Targets with ambiguous separators, traversal segments, controls, or matrix parameters are rejected. The outbound client builds its own Host and framing headers.

API keys have configured SHA-256 digests and are compared with `MessageDigest.isEqual`. Use randomly generated high-entropy keys. Spring Security's reactive JWT decoder pins HS256 and validates the configured issuer, audience, expiration, optional not-before, and safe subject. API-key names and JWT subjects use separate identity prefixes. Authenticated responses carry `Cache-Control: no-store` to guard against intermediary caching. `/api/catalog` uses one anonymous identity with no forwarded user context. Upstreams must accept trusted identity only from the gateway network. [Spring Security’s reactive JWT decoder](https://docs.spring.io/spring-security/site/docs/7.0.x/api/org/springframework/security/oauth2/jwt/NimbusReactiveJwtDecoder.html)

## Shared rate limiting

Redis stores one bucket per namespace, route, and verified identity. The Lua script reads Redis server time, computes the refill, checks the debit, and writes state and expiry atomically. A token is 1,000 milli-tokens. Each elapsed millisecond adds the numeric tokens-per-second setting in milli-tokens. The script clamps a backward clock to the previous update and caps accumulation at bucket capacity. Expiry is set for when the bucket could be full again, so lazy recreation starts at the correct capacity. Redis failure returns 503 within the quota timeout and never falls back to a local quota. A canceled request or a timeout after debit can consume a token because the Redis command might already have executed. [Redis Lua execution](https://redis.io/docs/latest/interact/programmability/eval-intro/), [Redis millisecond expiry](https://redis.io/docs/latest/commands/pexpire/)

## Upstream selection and resource limits

Each gateway keeps an atomic per-route round-robin cursor and a per-upstream Resilience4j breaker. An open breaker skips the endpoint. At the end of a two-second open interval, the next eligible request can make a single half-open probe. Four observations and a failure rate of at least 50% open the breaker. Transport and 5xx results count as failures. An empty-body GET or HEAD may use one alternate after a transport failure, timeout, or upstream 502/503/504. A mutation makes one network attempt at most. The Redis debit happens once regardless of failover.

The default per-attempt deadline is 1 s, the handler deadline is 3 s, and the connect and quota deadlines are each 400 ms. Request and response buffering are capped at 256 KiB and 1 MiB, admission at 64 requests per replica, and connection-pool waiting at 64 per origin. Netty write timeouts and graceful shutdown bound resource retention. A gateway can return an ambiguous result after an upstream accepted a mutation and lost the response. Use application-level idempotency for operations that need safe client retries.

## Health and observability

The management listener exposes Actuator health and Prometheus metrics via a separate localhost port. Liveness tracks the application. Readiness requires the application and Redis. Upstream reachability is reflected in passive breaker gauges and request outcomes, so readiness can remain up while both backends are down. Request metrics record handler latency to response creation, grouped by configured route and HTTP outcome. Attempt and breaker metrics use configured upstream names. Credentials, request bodies, identities and raw URLs are excluded from metric dimensions.
