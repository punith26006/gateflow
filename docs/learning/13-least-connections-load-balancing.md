# Least-connections balancing

## From first principles

**Problem.** Evenly assigning requests can still overload a peer that is doing slow work.

**Why GateFlow needs it.** GateFlow can prefer a less occupied eligible upstream within the local replica.

**Mechanism.** Snapshot active-attempt counts, sort ascending and keep the round-robin order for tied counts.

**Analogy.** In a supermarket, choose the line with fewer active shoppers, then rotate ties.

**Small example.** While A is serving one deliberately slow request and B is idle, prefer B for a new request.

## In GateFlow

ProxyClient samples AtomicInteger counts and increments only inside the authorized and subscribed attempt.

Read [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java).

### Read the code line by line

1. [ProxyClient.java:84](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L84) — ``return candidates.stream().map(node -> new Load(node, node.inFlight().get()))``. Read an immutable sample of each count.
2. [ProxyClient.java:85](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L85) — ``.sorted(Comparator.comparingInt(Load::inFlight)).map(Load::upstream).toList();``. Rank the current sample while retaining stable tie order.
3. [ProxyClient.java:94](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L94) — ``node.inFlight().incrementAndGet();``. Charge a slot to the actual attempt.
4. [ProxyClient.java:96](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L96) — ``.doFinally(ignored -> node.inFlight().decrementAndGet());``. Release the slot on terminal signals, including cancellation.

## Engineering implications

- **Data structures and algorithms.** Atomic per-upstream counts plus a stable sorted list.
- **Time and space.** O(U log U) candidate ordering and O(1) updates per attempt.
- **Concurrency.** Read and choose are intentionally not a distributed transaction; simultaneous requests can prefer the same peer.
- **Failure behavior.** An expired or failed attempt decrements on termination; breaker state can still exclude the best candidate.
- **Security.** An untrusted client cannot select a host by supplying counters.
- **Alternative.** Use power-of-two choices or central load feedback.
- **Tradeoff.** Local low-overhead estimates react to uneven duration but lose visibility into other replicas.

## Practice and interview

Run the busy-peer and cancellation assertion in ProxyClientTest.

**Question.** Why count attempts rather than TCP sockets?

**Answer.** An idle pooled connection consumes no current upstream work, while a request represents active application load.
