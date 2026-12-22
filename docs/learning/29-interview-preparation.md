# Interview preparation

## From first principles

**Problem.** Generic definitions are not evidence of project understanding.

**Why GateFlow needs it.** The interview story should trace actual files, facts and tradeoffs.

**Mechanism.** State the purpose, draw the request path, identify one invariant and explain one observed failure.

**Analogy.** A bridge engineer describes the load test and its limits rather than promising unlimited capacity.

**Small example.** The 12-of-34 burst demonstrates quota correctness, not the maximum users the gateway can support.

## In GateFlow

Use STATUS, final evidence and source references to answer from observed behavior.

Read [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java), [`src/main/java/com/gateflow/control/RouteControl.java`](../../src/main/java/com/gateflow/control/RouteControl.java), [`src/main/java/com/gateflow/control/RouteStore.java`](../../src/main/java/com/gateflow/control/RouteStore.java), [`demo/audit_test.py`](../../demo/audit_test.py).

### Read the code line by line

1. [GatewayHandler.java:84](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L84) — ``if (!decision.allowed()) {``. Show where denial stops the pipeline.
2. [RouteControl.java:112](../../src/main/java/com/gateflow/control/RouteControl.java#L112) — ``if (previous.revision() != expected) {``. Describe the first optimistic version check.
3. [RouteStore.java:30](../../src/main/java/com/gateflow/control/RouteStore.java#L30) — ``return db.sql("SELECT revision, routes FROM route_config WHERE singleton AND revision > :revision")``. Show where the conflict is enforced by the authority.
4. [audit_test.py:45](../../demo/audit_test.py#L45) — ``compose("stop", "-t", "1", "gateway-a")``. Reference the controlled gateway failure.

## Engineering implications

- **Data structures and algorithms.** Separate local counters, shared quota and persistent route state.
- **Time and space.** Explain constant bucket state versus exact-window event storage.
- **Concurrency.** Identify which guarantees are local and which cross replicas.
- **Failure behavior.** Bring one recovery timeline and one failure you actually observed.
- **Security.** Discuss local trust boundaries without claiming complete security.
- **Alternative.** Use a mature gateway for broad protocol and public edge requirements.
- **Tradeoff.** Writing a constrained gateway demonstrates systems reasoning and leaves clear operational gaps.

## Practice and interview

Give a two-minute explanation, then answer ten questions from the interview file without notes.

**Question.** What's an observed recovery issue you can defend?

**Answer.** A warm peer retained a PostgreSQL address after container recreation. The local stack gives that service a stable endpoint.
