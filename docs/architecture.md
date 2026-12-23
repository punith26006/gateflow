# Architecture

The [Kubernetes architecture](kubernetes.md) maps the same data plane to a Deployment, preserves the shared Redis quota, and keeps Prometheus behind a private metrics service. The Compose profiles continue to cover PostgreSQL-backed administration and the React console.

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
    O[Prometheus] --> M1[Gateway A management]
    O --> M2[Gateway B management]
    G1 -. metrics .-> M1
    G2 -. metrics .-> M2
    UI[React administration] --> G1
    G1 --> DB[(PostgreSQL route revision)]
    G2 --> DB
    D[Grafana] --> O
```

## Routing and trust

The handling sequence is admission, target validation, route and method selection, authentication, quota debit, bounded body read, then proxying. Each route references named upstreams from the immutable startup allowlist. The gateway uses its configured scheme, host and port and attaches the validated raw path and raw query. It does not follow upstream redirects. Targets with ambiguous separators, traversal segments, controls, or matrix parameters are rejected. The outbound client builds its own Host and framing headers.

API keys have configured SHA-256 digests and are compared with `MessageDigest.isEqual`. Use randomly generated high-entropy keys. Spring Security's reactive JWT decoder pins HS256 and validates the configured issuer, audience, expiration, optional not-before, and safe subject. API-key names and JWT subjects use separate identity prefixes. Authenticated responses carry `Cache-Control: no-store` to guard against intermediary caching. `/api/catalog` uses one anonymous identity with no forwarded user context. Upstreams must accept trusted identity only from the gateway network. [Spring Security’s reactive JWT decoder](https://docs.spring.io/spring-security/site/docs/7.0.x/api/org/springframework/security/oauth2/jwt/NimbusReactiveJwtDecoder.html)

## Shared rate limiting

Redis stores one bucket per namespace, route ID, quota settings and verified identity. The Lua script reads Redis server time, computes the refill, checks the debit, and writes state and expiry atomically. A token is 1,000 milli-tokens. Each elapsed millisecond adds the numeric tokens-per-second setting in milli-tokens. The script clamps a backward clock to the previous update and caps accumulation at bucket capacity. Expiry is set for when the bucket could be full again, so lazy recreation starts at the correct capacity. Redis failure returns 503 within the quota timeout. A canceled request or a timeout after debit can consume a token because the Redis command might already have executed. [Redis Lua execution](https://redis.io/docs/latest/interact/programmability/eval-intro/) · [Redis millisecond expiry](https://redis.io/docs/latest/commands/pexpire/)

## Upstream selection and resource limits

Each gateway keeps an atomic per-route round-robin cursor and a per-upstream Resilience4j breaker. An open breaker skips the endpoint. At the end of a two-second open interval, the next eligible request can make a single half-open probe. Four observations and a failure rate of at least 50% open the breaker. Transport and 5xx results count as failures. An empty-body GET or HEAD may use one alternate after a transport failure, timeout, or upstream 502/503/504. A mutation makes one network attempt at most. The Redis debit happens once regardless of failover.

The default per-attempt deadline is 1 s, the handler deadline is 3 s, and the connect and quota deadlines are each 400 ms. Request and response buffering are capped at 256 KiB and 1 MiB, admission at 64 requests per replica, and connection-pool waiting at 64 per origin. Netty write timeouts and graceful shutdown bound resource retention. A gateway can return an ambiguous result after an upstream accepted a mutation and lost the response. Use application-level idempotency for operations that need safe client retries.

## Route activation

The control plane persists one document and monotonically increasing revision using Spring Data R2DBC. A write reads the current document, validates the whole proposal against the fixed upstream allowlist, then atomically replaces the row if its revision matches `If-Match`. Concurrent writers using the same revision produce one winner. Each gateway publishes its own immutable route table after a successful commit or after reading and validating a committed revision. In-flight requests retain their selected policy. A gateway polls every 500 ms when idle and drops a polling tick while its previous refresh is pending. A newly committed revision can therefore be visible on one replica before the other. Request routing uses the captured snapshot without a database call. Cold replicas return 503 until they load a persisted snapshot. Warm replicas keep the last valid snapshot during a PostgreSQL outage. [Spring Data R2DBC](https://docs.spring.io/spring-data/relational/reference/4.0/r2dbc/entity-persistence.html)

## Optional policies

Least connections sorts a snapshot of local in-flight counts. Round robin supplies tie order. Counts release on completion, failure, and cancellation. Redis supports an exact sliding window using a sorted set of admitted requests in `(now - window, now]`. Each set holds at most the configured capacity with a TTL. Quota policy parameters are in the key so replicas processing different revisions cannot write incompatible algorithms or refill rates into the same state.

Caching requires a public, explicitly enabled route. A bodyless request must be GET and carry no credentials, cookies, range or conditional directives. The bounded local cache covers raw path and query plus Accept, Accept-Language and Accept-Encoding. The origin must declare public freshness with a positive max-age. Cookies, private/no-store/no-cache directives, unexpected Vary headers and error responses prevent storage. Freshness is limited by both route configuration and origin policy. Cache hits still spend one shared quota token.

## Health and observability

The management listener exposes Actuator health and Prometheus metrics via a separate localhost port. Liveness tracks the application. Readiness requires the application, Redis, and in the control profile an activated route snapshot. Upstream reachability is measured independently of readiness, which can remain up while both backends are down. Request metrics record handler latency to response creation, grouped by configured route and HTTP outcome. Admission overload uses its own bounded label. Attempt and breaker metrics use configured upstream names. Credentials, request bodies, identities and raw URLs are excluded from metric dimensions.

The local stack also runs an independent bounded HEAD probe of the configured upstreams. Its last result is separate from the traffic circuit, so a responding probe can coexist with a locally open circuit. The probe path comes from startup configuration.

## HTTP request lifecycle

```mermaid
flowchart LR
  A[Netty ingress] --> B[Admission filter]
  B --> C[Target, route and method]
  C --> D[Authenticate]
  D --> E[Redis quota]
  E --> F[Capped body and cache check]
  F -- Miss or bypass --> G[Candidate and circuit]
  G --> H[Upstream]
  F -- Hit --> I[Response]
  H --> I
  I --> J[Metrics and release]
```

Admission, target validation and route matching precede authentication. GateFlow checks quota before serving a cache hit.

## Authentication flow

```mermaid
flowchart TD
  A[Selected route] --> B{Access policy}
  B -- Public --> P[Anonymous quota identity]
  B -- API key --> K[Configured digest comparison]
  B -- JWT --> J[Library verification and claims validation]
  K --> V{Accepted}
  J --> V
  V -- Yes --> I[Verified identity]
  V -- No --> U[401]
```

The combined mode accepts one permitted credential type. Admin authentication uses a separate verifier outside this data-plane flow.

## Balancing

```mermaid
flowchart LR
  A[Route peers] --> B[Rotate start cursor]
  B --> C{Least connections}
  C -- Yes --> D[Rank by local in-flight count]
  C -- No --> E[Retain rotation]
  D --> F[Circuit permission]
  E --> F
  F -- Denied --> G[Next eligible peer]
  F -- Allowed --> H[Count and execute attempt]
  H --> I[Release count on terminal signal]
```

## Circuit state

```mermaid
stateDiagram-v2
  [*] --> Closed
  Closed --> Open: Threshold reached
  Open --> HalfOpen: Cooldown and eligible call
  HalfOpen --> Closed: Successful permitted trial
  HalfOpen --> Open: Failed trial
```

## Monitoring architecture

```mermaid
flowchart LR
  A[Gateway A Actuator] --> P[Prometheus]
  B[Gateway B Actuator] --> P
  P --> F[Grafana]
  P --> C[Authenticated control metrics]
  C --> U[React console]
```

See [database design](database-design.md) for the Redis algorithm, configuration propagation, and PostgreSQL schema diagrams.
