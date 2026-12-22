# Live configuration updates

## From first principles

**Problem.** Database persistence alone does not refresh the in-memory route used by live requests.

**Why GateFlow needs it.** GateFlow must converge without restarting its two proxies or mixed policy within one request.

**Mechanism.** Poll an authoritative version and publish the validated replacement with an atomic reference.

**Analogy.** Each station downloads a new timetable and swaps the complete sheet at once.

**Small example.** One replica may see revision 12 before the other, but the same request never combines revision 11 routing with revision 12 quota.

## In GateFlow

RouteControl periodically reads and validates the document. RouteTable only installs newer known versions.

Read [`src/main/java/com/gateflow/control/RouteControl.java`](../../src/main/java/com/gateflow/control/RouteControl.java), [`src/main/java/com/gateflow/routing/RouteTable.java`](../../src/main/java/com/gateflow/routing/RouteTable.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java).

### Read the code line by line

1. [RouteControl.java:48](../../src/main/java/com/gateflow/control/RouteControl.java#L48) — ``refreshLoop = Flux.interval(Duration.ZERO, Duration.ofMillis(500))``. Schedule periodic source checks.
2. [RouteControl.java:59](../../src/main/java/com/gateflow/control/RouteControl.java#L59) — ``Mono<Revision> updated = store.read(revision);``. Fetch a revision newer than the captured one.
3. [RouteControl.java:63](../../src/main/java/com/gateflow/control/RouteControl.java#L63) — ``return updated.doOnNext(next -> table.install(next.revision(), validate(next.routes())))``. Validate before handing the snapshot to the route table.
4. [RouteTable.java:33](../../src/main/java/com/gateflow/routing/RouteTable.java#L33) — ``active.getAndUpdate(previous -> revision > previous.revision() ? proposal : previous);``. Apply monotonic atomic publication.
5. [GatewayHandler.java:66](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L66) — ``if (!snapshot.ready()) {``. Keep a cold replica unavailable until activation.

## Engineering implications

- **Data structures and algorithms.** Versioned PostgreSQL document, atomic reference and immutable snapshot.
- **Time and space.** Polling is fixed per replica; list construction happens on changes rather than per request.
- **Concurrency.** Older results cannot overwrite newer ones. Each request retains its captured snapshot.
- **Failure behavior.** Warm replicas serve the previous version through outage; cold replicas return 503.
- **Security.** Validate stored data again and limit permitted destinations.
- **Alternative.** Use managed watches or PostgreSQL notifications with polling fallback.
- **Tradeoff.** Polling is robust and small-scale, with eventual convergence and extra periodic reads.

## Practice and interview

Run the live edit under traffic and identify observations before and after activation.

**Question.** Is a successful PATCH or PUT an all-replica barrier?

**Answer.** No. It confirms a committed revision. Each peer subsequently validates and activates it.
