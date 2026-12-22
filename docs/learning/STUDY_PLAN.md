# GateFlow self-study plan

## First two hours

| Time | Work | Check |
| --- | --- | --- |
| 0–15 min | Read chapters 01–02 and draw the architecture without looking at the diagram. | Distinguish the client, proxy, upstream, Redis, PostgreSQL and monitoring paths. |
| 15–35 min | Start the local demo. Call catalog GET and HEAD and inspect each replica’s state. | Explain two separate connections and where each port is used. |
| 35–60 min | Read GatewayHandler, RequestAuthentication and RedisTokenBucket with chapters 04–11. | Trace success, missing credentials and 429. |
| 60–80 min | Read ProxyClient, RoundRobin and ResponseCache. | Draw the two-attempt safe-read sequence and compare it with POST. |
| 80–100 min | Open the console and compare active revisions. Read RouteControl and RouteStore. | Explain stale writes and warm versus cold behavior. |
| 100–120 min | Run selected JVM tests and read one benchmark row. | Explain one invariant and one observation with a source and evidence reference. |

## Seven-day roadmap

| Day | Read | Implement or debug | Discuss from memory |
| --- | --- | --- | --- |
| 1. HTTP and setup | Chapters 01–06 and GatewayHandler | Draw the basic request flow. Use `curl.exe -i http://127.0.0.1:8080/api/catalog` and compare GET and HEAD. Inspect why an unmatched segment returns 404. | Connection framing, trust boundaries, route match order. |
| 2. Identity and shared quota | Chapters 07–11, RequestAuthentication and both Lua files | Implement token-bucket refill and exact-window trimming independently with plain Java collections. Model a rollback in a unit fixture. | Why one Redis script serializes the quota decision across replicas. |
| 3. Balancing and resilience | Chapters 12–15, ProxyClient and Upstream | Implement a round-robin cursor. Draw closed/open/half-open transitions. Run `.\mvnw.cmd -B -ntp -Dtest=ProxyClientTest test` and explain a cancellation. | Difference between selection, breaker permission and retry budget. |
| 4. Cache and control | Chapters 16–19, ResponseCache, RouteStore and RouteControl | In the audit project create a temporary public route. Change the quota, verify a new revision on both ports, and reason about an old cache revision. | Conditional writes, warm vs cold replica, and effective Vary headers. |
| 5. Operations and security | Chapters 20–24 and test sources | Run `python demo/manage.py smoke --faults` only in your own disposable stack. Read both management listeners and draw private versus host-published services. | A process failure is different from host failure. Explain policy and network controls. |
| 6. Benchmark and scaling | Chapters 25–28, k6 script and raw CSV | Recompute success RPS and combined error rate. Design a regional quota topology and compare it with immediate global consistency. | Why p95 and errors must be interpreted together. |
| 7. Interview and demo | Chapters 29–30, interview and resume files | Record a five-minute local explanation. Run `.\demo\audit.ps1 -RunId study01` after setup. Review a fault log and annotate the first unexpected state. | Defend one resolved bug and one known limitation with actual evidence. |

## Mock interview drill

1. Draw the route and quota path before naming a framework.
2. Explain how a gateway can stop serving a failing upstream without retrying a mutation.
3. Trace two concurrent management writes with the same ETag.
4. Explain the proof provided by the 12-admit, 22-deny test and what it leaves unmeasured.
5. Sketch a multi-region version and state how it changes availability, latency and consistency.

## Self-assessment

- [ ] I can find and compare the two Redis scripts and explain each boundary.
- [ ] I can trace a normal request, 401, 429, deadline, and cache hit by class and method.
- [ ] I can reconstruct the database revision flow and reason about a cold replica.
- [ ] I can explain local synchronization and Redis/PostgreSQL serialization separately.
- [ ] I can reproduce the Compose demo and audit without touching unrelated or live data.
- [ ] I can interpret RPS, percentiles, 429s and non-quota errors from raw results.
- [ ] I can name three production gaps and explain why they matter.
