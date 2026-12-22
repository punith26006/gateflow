# Timeouts, retries and failover

## From first principles

**Problem.** A slow primary can block clients and a repeated mutation can duplicate work.

**Why GateFlow needs it.** GateFlow needs deadline budgets and bounded safe alternatives.

**Mechanism.** Each layer limits waiting. A retry may spend time remaining in the overall budget; an operation with side effects requires a stronger idempotency contract.

**Analogy.** When a receptionist cannot reach one office, they may call another for a question, but they do not place a second order blindly.

**Small example.** An empty GET can fail over from A to B. A POST timeout is returned without replay.

## In GateFlow

ProxyClient disables transport retries and permits one alternative only for empty-body GET or HEAD.

Read [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java).

### Read the code line by line

1. [ProxyClient.java:62](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L62) — ``.disableRetry(true);``. Disable implicit reruns in the outbound client.
2. [ProxyClient.java:70](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L70) — ``boolean canRetry = request.body().length == 0``. Check method and actual body before arming the budget.
3. [ProxyClient.java:95](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L95) — ``return Mono.defer(() -> exchange(node, request)).timeout(limits.attemptTimeout())``. Apply the attempt deadline to the subscribed exchange.
4. [ProxyClient.java:105](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L105) — ``return next(nodes, index + 1, request, attempts - 1, failure);``. Spend one actual retry when switching candidates.
5. [GatewayHandler.java:95](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L95) — ``.timeout(limits.requestTimeout())``. Apply the outer handler deadline.

## Engineering implications

- **Data structures and algorithms.** Per-attempt and total timers, candidate list and integer budget.
- **Time and space.** Worst-case transport attempts two for eligible reads and one for mutations.
- **Concurrency.** Cancel timed-out work, but never assume the peer rolled back after seeing cancellation.
- **Failure behavior.** Errors may become 502, 503 or 504. A peer can apply a mutation before its reply is lost.
- **Security.** Avoid replay of requests with bodies or unsafe methods.
- **Alternative.** Use client-provided idempotency keys and atomic result storage for mutation retries.
- **Tradeoff.** Bounded failover improves availability without unlimited amplification.

## Practice and interview

Compare the presence of a single POST attempt and two timed-out GET attempts in the tests.

**Question.** Why are timeout and cancellation different from undo?

**Answer.** The peer or Redis may have committed even though we stopped waiting.
