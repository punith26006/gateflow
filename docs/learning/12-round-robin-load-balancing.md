# Round-robin balancing

## From first principles

**Problem.** A fixed first upstream takes all traffic.

**Why GateFlow needs it.** GateFlow alternates candidates for equivalent replicas and has a deterministic alternate order.

**Mechanism.** Advance a cursor modulo list length. Return the peers from that position around the ring.

**Analogy.** A dealer starts each round with the next player.

**Small example.** With peers A, B and C, three consecutive starts are A, B and C.

## In GateFlow

A Caffeine map keeps a cursor for each route and ordered upstream combination. Circuit permission can still skip a candidate.

Read [`src/main/java/com/gateflow/proxy/ProxyClient.java`](../../src/main/java/com/gateflow/proxy/ProxyClient.java), [`src/main/java/com/gateflow/balance/RoundRobin.java`](../../src/main/java/com/gateflow/balance/RoundRobin.java).

### Read the code line by line

1. [ProxyClient.java:78](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L78) — ``var key = new PoolKey(route.id(), route.upstreams());``. Key rotation to a route and ordered peer list.
2. [RoundRobin.java:20](../../src/main/java/com/gateflow/balance/RoundRobin.java#L20) — ``int start = cursor.getAndUpdate(index -> (index + 1) % nodes.size());``. Reserve one starting slot atomically.
3. [RoundRobin.java:23](../../src/main/java/com/gateflow/balance/RoundRobin.java#L23) — ``ordered.add(nodes.get((start + offset) % nodes.size()));``. Rotate the list using the chosen start.
4. [ProxyClient.java:82](../../src/main/java/com/gateflow/proxy/ProxyClient.java#L82) — ``return candidates;``. Round robin keeps candidate order without load ranking.

## Engineering implications

- **Data structures and algorithms.** Immutable input list and AtomicInteger cursor.
- **Time and space.** Choose the start in O(1), then construct candidate order in O(U) for U peers.
- **Concurrency.** Atomic updates prevent a lost increment. Completion order need not match assignment order.
- **Failure behavior.** Open circuits and failed attempts affect the observed response distribution.
- **Security.** Only configured peers enter a candidate list.
- **Alternative.** Use deterministic hashing by key for affinity.
- **Tradeoff.** Simple and fair for comparable request costs; it ignores current request duration.

## Practice and interview

Run RoundRobinTest, then send several healthy catalog requests and inspect X-Demo-Upstream.

**Question.** Is round robin measured by start order or completion order?

**Answer.** Candidate start order. Different upstream durations and breakers can reorder observed results.
