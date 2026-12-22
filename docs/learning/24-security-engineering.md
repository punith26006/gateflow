# Defensive security engineering

## From first principles

**Problem.** A gateway crosses trust boundaries with user input.

**Why GateFlow needs it.** GateFlow must protect origins, identity, framing, resource limits and sensitive metadata.

**Mechanism.** Validate before expensive work, enforce trusted policy and rebuild context at each hop.

**Analogy.** A mailroom validates addressees and replaces untrusted labels before internal delivery.

**Small example.** A configured orders request must present accepted credentials and still only reaches a known origin.

## In GateFlow

The audit checks positive behavior and defensive invariants using the local fixtures.

Read [`src/main/java/com/gateflow/config/GatewayConfig.java`](../../src/main/java/com/gateflow/config/GatewayConfig.java), [`src/main/java/com/gateflow/auth/RequestAuthentication.java`](../../src/main/java/com/gateflow/auth/RequestAuthentication.java), [`src/main/java/com/gateflow/proxy/ProxyHeaders.java`](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java), [`src/main/java/com/gateflow/proxy/ResponseCache.java`](../../src/main/java/com/gateflow/proxy/ResponseCache.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java).

### Read the code line by line

1. [GatewayConfig.java:55](../../src/main/java/com/gateflow/config/GatewayConfig.java#L55) — ``require(upstreams.keySet().containsAll(route.upstreams()), "Route references an unknown upstream");``. Reject routes pointing outside the operator allowlist.
2. [RequestAuthentication.java:55](../../src/main/java/com/gateflow/auth/RequestAuthentication.java#L55) — ``if (auth.size() == 1 && apiKeys.isEmpty() && mode != AuthMode.API_KEY && jwtDecoder != null) {``. Require one relevant Authorization input.
3. [ProxyHeaders.java:13](../../src/main/java/com/gateflow/proxy/ProxyHeaders.java#L13) — ``private static final Set<String> HOP_BY_HOP = Set.of("connection", "keep-alive", "proxy-authenticate",``. Identify hop metadata that must not be passed through.
4. [ResponseCache.java:60](../../src/main/java/com/gateflow/proxy/ResponseCache.java#L60) — ``HttpHeaders forwarded = request.headers();``. Base cached representations on effective forwarding metadata.
5. [GatewayHandler.java:79](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L79) — ``if (incoming.getContentLength() > limits.requestBytes()) {``. Reject a declared oversized body before forwarding.

## Engineering implications

- **Data structures and algorithms.** Origin map, bounded header/byte collections and typed credentials.
- **Time and space.** Input-processing cost grows with bounded payload size.
- **Concurrency.** Concurrent requests use validated immutable state.
- **Failure behavior.** Invalid requests stop at their trust boundary; dependency failures fail closed where specified.
- **Security.** No credentials in labels or committed artifacts. Keep management local behind network controls.
- **Alternative.** Use a hardened edge tier with asymmetric credentials and managed IAM.
- **Tradeoff.** The controlled demo offers explicit invariants with narrower protocol scope than a hardened proxy.

## Practice and interview

Draw client, admin, Redis and upstream trust boundaries and list which headers cross each hop.

**Question.** What constrains an outbound host?

**Answer.** A route names a configured peer; request path and query do not supply the origin.
