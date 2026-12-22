# Complete request walkthrough

## From first principles

**Problem.** Stage order determines which work occurs on successful and rejected traffic.

**Why GateFlow needs it.** A developer should be able to trace source symbols rather than describe an imaginary pipeline.

**Mechanism.** Admission wraps the request. Route policy chooses authentication. The verified identity spends quota. Cache and actual attempts follow.

**Analogy.** A library checks capacity, membership policy and a borrowing allowance before a shelf visit.

**Small example.** A catalog cache hit serves a stored payload after one quota decision and makes no upstream call.

## In GateFlow

GatewayHandler chooses policy, ProxyClient owns transport attempts, and GatewayMetrics observes outcomes.

Read [`src/main/java/com/gateflow/proxy/AdmissionFilter.java`](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java), [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java).

### Read the code line by line

1. [AdmissionFilter.java:27](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java#L27) — ``if (!slots.tryAcquire()) {``. Bound in-flight exchanges.
2. [GatewayHandler.java:69](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L69) — ``Route route = snapshot.match(target.rawPath());``. Select the request policy first.
3. [GatewayHandler.java:82](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L82) — ``Mono<ServerResponse> result = Mono.defer(() -> auth.authenticate(route.auth(), incoming))``. Resolve the authorized or public identity.
4. [GatewayHandler.java:83](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L83) — ``.flatMap(identity -> limiter.acquire(route, identity.id()).flatMap(decision -> {``. Spend at most one quota decision for the request.
5. [GatewayHandler.java:89](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L89) — ``return readBody(request).flatMap(body -> cache.forward(snapshot.revision(), route,``. Serve through cache or attempt an upstream.
6. [ProxyClient.java:99](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L99) — ``.transformDeferred(CircuitBreakerOperator.of(node.breaker()))``. Check the circuit before doing transport work.
7. [GatewayHandler.java:136](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L136) — ``return response.doOnNext(reply -> metrics.request(route, Integer.toString(reply.statusCode().value()), start))``. Record the handler result.

## Engineering implications

- **Data structures and algorithms.** One immutable route snapshot, reactive publishers and a bounded body.
- **Time and space.** Local work is bounded by headers, routes and body size, plus external waits.
- **Concurrency.** In-flight versions can differ without mixing settings within a request.
- **Failure behavior.** 401 stops before Redis; 429 stops before transport; eligible errors can get one alternate.
- **Security.** Only derived identity is sent to an upstream.
- **Alternative.** Use reusable framework filters around an established proxy.
- **Tradeoff.** Explicit orchestration reveals the tradeoffs but requires ongoing review.

## Practice and interview

Draw the happy path and cross out skipped steps for 401, 429 and cache-hit cases.

**Question.** Which comes first, route matching or authentication?

**Answer.** Route matching, because the selected route determines authentication.
