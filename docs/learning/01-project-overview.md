# Project overview

## From first principles

**Problem.** Clients need one consistent entry point across several upstream processes.

**Why GateFlow needs it.** GateFlow puts authentication, admission, policy and telemetry in two equivalent gateways.

**Mechanism.** A client connects to a gateway, which makes its own upstream connection. Redis mediates quota decisions. PostgreSQL supplies route policy to each gateway independently.

**Analogy.** A building reception desk verifies visitors, checks an access list and directs them to an open office.

**Small example.** A public catalog GET can reach either upstream. An orders POST also needs a recognized identity.

## In GateFlow

The data plane serves buffered HTTP/1.1. Management writes update PostgreSQL and the dashboard reads summarized Prometheus metrics.

Read [`compose.yaml`](../../compose.yaml), [`src/main/java/com/gateflow/GateFlowApplication.java`](../../src/main/java/com/gateflow/GateFlowApplication.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java), [`src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java`](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java).

### Read the code line by line

1. [compose.yaml:1](../../compose.yaml#L1) — ``name: gateflow``. Compose identifies the local stack.
2. [GateFlowApplication.java:13](../../src/main/java/com/gateflow/GateFlowApplication.java#L13) — ``SpringApplication.run(GateFlowApplication.class, args);``. Boot assembles the reactive dependencies and starts the servers.
3. [GatewayHandler.java:69](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L69) — ``Route route = snapshot.match(target.rawPath());``. Each request evaluates a published route snapshot.
4. [RedisTokenBucket.java:45](../../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java#L45) — ``return redis.execute(sliding ? WINDOW : BUCKET, List.of(key), arguments)``. Quota allocation is external to either gateway process.

## Engineering implications

- **Data structures and algorithms.** Immutable routes, atomic cursors, Redis state, local circuit state.
- **Time and space.** Route matching scans at most the configured 64 routes. External latency dominates local selection.
- **Concurrency.** Two gateways can serve concurrently but share only the explicitly external state.
- **Failure behavior.** A Redis outage rejects quota-checked traffic. A warm replica can retain its PostgreSQL snapshot.
- **Security.** Credentials stay in the originating gateway. Upstream destinations come from named configuration.
- **Alternative.** Use an established edge proxy and a separate policy service.
- **Tradeoff.** Implementing the pipeline exposes the design decisions while limiting protocol scope.

## Practice and interview

Start the demo, then draw each dependency from memory. Check health on ports 9091 and 9092.

**Question.** What changes when a second gateway starts?

**Answer.** Capacity can rise, while Redis still enforces one quota and each replica has its own connection pool and circuits.
