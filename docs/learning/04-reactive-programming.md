# Reactive programming

## From first principles

**Problem.** Most proxy time is spent waiting for networks and a thread-per-wait model scales poorly.

**Why GateFlow needs it.** The same event loops service many concurrent client and dependency connections.

**Mechanism.** Mono represents zero or one terminal value and Flux represents a sequence. flatMap composes dependent I/O. Subscriptions activate cold work and cancellation propagates upstream.

**Analogy.** One cook starts several timers and returns when each dish is ready.

**Small example.** A quota Mono completes before a body Mono and outbound exchange are subscribed.

## In GateFlow

The request chain uses reactive Redis and Reactor Netty. Admission limits guard the full WebFlux exchange, even when the chain is canceled.

Read [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java), [`src/main/java/com/gateflow/proxy/AdmissionFilter.java`](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java).

### Read the code line by line

1. [GatewayHandler.java:82](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L82) — ``Mono<ServerResponse> result = Mono.defer(() -> auth.authenticate(route.auth(), incoming))``. Authentication starts at subscription.
2. [GatewayHandler.java:83](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L83) — ``.flatMap(identity -> limiter.acquire(route, identity.id()).flatMap(decision -> {``. Only success proceeds to the shared quota check.
3. [GatewayHandler.java:95](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L95) — ``.timeout(limits.requestTimeout())``. Bound overall work in the handler.
4. [AdmissionFilter.java:33](../../src/main/java/com/gateflow/proxy/AdmissionFilter.java#L33) — ``return Mono.defer(() -> chain.filter(exchange)).doFinally(ignored -> slots.release());``. Completion, failure and cancellation all release capacity.

## Engineering implications

- **Data structures and algorithms.** Reactive publishers and bounded admission semaphore.
- **Time and space.** There is one logical chain per admitted request. Pending network and body work still consume memory.
- **Concurrency.** Never block an I/O event loop waiting for SQL, Redis or another Mono.
- **Failure behavior.** Cancellation stops subscribed work where possible. External effects can already have committed.
- **Security.** Finite admission, timeouts and byte caps constrain cost from clients.
- **Alternative.** Use an imperative virtual-thread design with asynchronous clients or an explicit lifecycle.
- **Tradeoff.** Reactive composition exposes cancellation but requires attention to operator scope.

## Practice and interview

Run AdmissionFilterTest and explain why doOnSuccess alone would leak a slot.

**Question.** Does reactive imply unlimited concurrency?

**Answer.** No. Bound socket acquisition, in-flight requests, body aggregation and total elapsed time separately.
