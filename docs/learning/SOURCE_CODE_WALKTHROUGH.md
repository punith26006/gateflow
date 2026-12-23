# GateFlow source walkthrough

Read the data-plane route first. Then follow the management write path. They share validation and immutable configuration but have different dependencies and deadlines.

## Repository map

| Directory | What it contains |
| --- | --- |
| [Java application](../../src/main/java/com/gateflow/) | Boot entry point, configuration, authentication, routing, Redis, proxy, breakers and control plane |
| [Runtime configuration](../../src/main/resources/) | Startup YAML and the two Lua policies |
| [Java tests](../../src/test/java/com/gateflow/) and [Redis integration](../../src/redis-it/java/com/gateflow/ratelimit/) | JVM regression tests and actual Redis fixtures |
| [Dashboard](../../dashboard/) | React console, API adapter, Nginx endpoint and browser test |
| [Infra](../../infra/) | PostgreSQL schema, Prometheus/Grafana provisioning and separate benchmark stack |
| [Demo](../../demo/) | Python upstream fixtures, Compose lifecycle and assertion-driven fault scripts |
| [Benchmarks](../../benchmarks/) | k6 workload, orchestrator and raw run summaries |
| [VM release](../../deploy/) | `bootstrap.py` prepares private state. `release.py` switches images and uses `smoke.py` to decide whether to restore the previous tags. Nginx exposes the public catalog and status snapshots. |
| [Kubernetes lab](../../k8s/) and [Helm chart](../../charts/gateflow/) | `lab.py` creates the disposable configuration and checks runtime state. The chart renders the gateway workloads, Services, policies, HPA and disruption budget. |
| [Terraform](../../infra/terraform/digitalocean/) | Provider resources for the DigitalOcean option. Local validation uses a disabled backend. |
| [CI](../../.github/workflows/ci.yml) | Hosted workflow declaration for the Maven, dashboard and optional Compose checks |

## Java classes and their callers

Paths below are relative to `src/main/java/com/gateflow/`. The method descriptions give the input, output, control boundary and state when those affect behavior.

| Class | Callers and dependencies | Important behavior and state |
| --- | --- | --- |
| [GateFlowApplication](../../src/main/java/com/gateflow/GateFlowApplication.java) | JVM → Spring Boot | `main(args)` initializes the ApplicationContext and reactive listeners. It owns wiring, not runtime request decisions. |
| [GatewayConfig](../../src/main/java/com/gateflow/config/GatewayConfig.java) | Boot binder, GatewayHandler, RouteControl, RedisTokenBucket, ProxyClient | Typed immutable settings and records for routes, auth, quota and limits. Constructors reject unsupported values and duplicate paths. `validateManagedRoutes` applies the same constraints to a proposed document. |
| [NettyLimits](../../src/main/java/com/gateflow/config/NettyLimits.java) | Boot’s Netty server factory | Configures HTTP/1 request decoder length validation and a bounded socket write wait. Transport failures can terminate an exchange before application routing. |
| [RequestTarget](../../src/main/java/com/gateflow/routing/RequestTarget.java) | GatewayHandler and UpstreamHealth | `from(URI)` validates a path and retains raw query. `at(origin)` appends the target to a trusted origin. Record values are immutable. |
| [RouteTable](../../src/main/java/com/gateflow/routing/RouteTable.java) | GatewayHandler and RouteControl | `current()` returns an immutable longest-first snapshot. `install` uses an atomic reference and ignores stale revisions. `Snapshot.match` returns one route or null. |
| [RequestAuthentication](../../src/main/java/com/gateflow/auth/RequestAuthentication.java) | GatewayHandler → Spring Security JWT decoder | `authenticate(mode, headers)` returns a reactive verified/public identity or an empty result. Immutable key configuration, independent per-call digest work and reactive JWT verification. |
| [AdmissionFilter](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java) | WebFlux on incoming exchanges | `filter(exchange, chain)` acquires a semaphore permit or responds 503. The terminal callback releases admitted slots even on disconnect. |
| [GatewayHandler](../../src/main/java/com/gateflow/proxy/GatewayHandler.java) | WebFlux router → RouteTable, auth, quota, cache, metrics | `handle` validates, captures a route, decides quota, joins capped request buffers, delegates and maps statuses. Buffer release is in a finally block. The handler bounds elapsed processing time. |
| [ProxyHeaders](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java) | GatewayHandler and ProxyClient | Stateless transformations copy allowed headers into a fresh map. Request identity is rebuilt and transport framing is owned by the HTTP client. |
| [QuotaLimiter](../../src/main/java/com/gateflow/ratelimit/QuotaLimiter.java) | GatewayHandler and RedisTokenBucket | Defines the asynchronous decision boundary. `Decision` interprets the retry delay and converts it to whole HTTP seconds. |
| [RedisTokenBucket](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java) | GatewayHandler → Spring Data Redis and Lua | `acquire(route, identity)` keys and invokes either policy. A single returned delay becomes a decision; errors map to unavailable. State lives in Redis, not in fields of this class. |
| [RoundRobin](../../src/main/java/com/gateflow/balance/RoundRobin.java) | ProxyClient | `candidates()` reserves a starting index with an atomic cursor and returns the rotated order. The underlying peer list is immutable. |
| [Upstream](../../src/main/java/com/gateflow/resilience/Upstream.java) | ProxyClient and GatewayMetrics | Holds an allowlisted origin, a local Resilience4j circuit and an atomic active-attempt count. Circuit and counter lifetimes are per gateway process. |
| [ProxyClient](../../src/main/java/com/gateflow/proxy/ProxyClient.java) | ResponseCache, with Reactor Netty client and breaker operator | `forward` chooses order and retry budget. `next` acquires circuit permission and tracks load. `exchange` forwards with bounded body decoding. Transport failures map to bounded outcomes. |
| [ResponseCache](../../src/main/java/com/gateflow/proxy/ResponseCache.java) | GatewayHandler → ProxyClient and Caffeine | `forward` returns an eligible fresh result or calls the proxy. Revision and effective request selectors key entries. No trust is placed in raw client variant metadata that was removed during forwarding. |
| [GatewayMetrics](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java) | AdmissionFilter, GatewayHandler and ProxyClient → MeterRegistry | Records handler time, attempts and circuit state. Limits distinct route-label values. Uses operator names and fixed outcomes. |
| [UpstreamHealth](../../src/main/java/com/gateflow/proxy/UpstreamHealth.java) | Boot lifecycle → no-retry Reactor Netty HEAD client | Probes fixed configured endpoints with bounded concurrency and deadline, exports last result and cancels the subscription on shutdown. It never mutates circuit permission. |
| [ManagedRoute](../../src/main/java/com/gateflow/control/ManagedRoute.java) | ControlApi JSON codec and RouteControl | Immutable control DTO. `toRoute()` maps operators’ selections into the validated runtime domain. |
| [RouteStore](../../src/main/java/com/gateflow/control/RouteStore.java) | RouteControl → R2DBC and PostgreSQL | `read`, `seed` and `replace` bind arguments and map immutable documents. A conditional UPDATE has one winner at a matching revision. Operations are bounded and reactive. |
| [RouteControl](../../src/main/java/com/gateflow/control/RouteControl.java) | ControlApi and lifecycle polling → store and route table | Builds and validates whole proposals, invokes conditional replacement and installs committed revisions. Poll failures mark the source unhealthy while retaining already-active state. |
| [ControlApi](../../src/main/java/com/gateflow/control/ControlApi.java) | WebFlux management router → RouteControl and Prometheus | Checks separate bearer credentials, JSON and preconditions, maps responses and reads bounded indirect metrics. No backend URL is supplied by a client. |

## Complete authenticated request

1. Reactor Netty parses the HTTP message and WebFlux invokes `AdmissionFilter.filter`.
2. `GatewayHandler.handle` builds `RequestTarget`, captures a `RouteTable.Snapshot`, matches the route, and checks method and declared length. Route matching comes before auth because it determines the credential mode.
3. `RequestAuthentication.authenticate` accepts one API key or JWT according to that route. It creates an Identity without passing a credential upstream.
4. `RedisTokenBucket.acquire` sends the namespaced key and policy parameters to the selected script. An allow resumes the handler.
5. The handler rebuilds outbound headers with `ProxyHeaders.request`, joins the incoming body under the configured limit, then calls `ResponseCache.forward` with the captured route revision.
6. On a miss or bypass `ProxyClient.forward` rotates or ranks peers. `next` checks a circuit, subscribes to the connection attempt, and tracks leased capacity.
7. `ProxyClient.exchange` sends the method, effective headers and body to the configured origin plus path/query. It receives a bounded response and strips hop metadata.
8. `GatewayHandler.toResponse` builds the status, permitted headers and body. The handler timer measures response construction. WebFlux writes the result, and the admission permit covers the exchange until termination. Each upstream counter covers its own attempt.

| Alternative | Actual path |
| --- | --- |
| Unauthorized | Empty result from RequestAuthentication reaches the handler’s 401. Redis and the proxy are skipped. |
| Rate limited | Redis returns a positive delay. GatewayHandler produces 429 with rounded Retry-After before reading an outbound body or acquiring upstream transport. |
| Upstream failure | ProxyClient classifies deadline, transport or response status. A failed or denied candidate can move an eligible read to one alternate. Non-retryable responses or exhausted budgets complete the request. |
| Cache hit | Authentication and quota still run. A matching public key with freshness left returns stored reply and Age without a new upstream attempt. |
| Live update | ControlApi checks the admin header and If-Match. RouteControl rereads the document, validates the proposal and executes RouteStore.replace. The replica handling the write can publish immediately. Its peer installs the committed document on a later poll. An older poll result cannot replace a newer revision. |

### Read the dashboard and deployment entry points

1. [`dashboard/src/api.ts`](../../dashboard/src/api.ts) builds a same-origin request with the administrator header and the current revision for writes. It maps non-2xx responses to `ApiError`. [`dashboard/src/main.tsx`](../../dashboard/src/main.tsx) owns login, monitoring refresh and route editing.
2. [`demo/manage.py`](../../demo/manage.py) creates local credentials, starts or stops the named project and runs end-to-end smoke assertions. [`demo/control_test.py`](../../demo/control_test.py) exercises revision, route persistence and policy behavior. [`demo/audit_test.py`](../../demo/audit_test.py) checks process failures, cancellation and the mutation budget.
3. [`deploy/status_snapshot.py`](../../deploy/status_snapshot.py) reads fixed Prometheus queries and writes the aggregate status file consumed by the edge. [`deploy/edge/nginx.conf.template`](../../deploy/edge/nginx.conf.template) defines the public URL allowlist and HTTPS listener.

For a first source exercise, trace an authorized GET and a quota denial side by side. Locate the last line both execute inside `GatewayHandler.handle`, then explain why the denied request consumes neither an upstream permit nor a cache lookup.
