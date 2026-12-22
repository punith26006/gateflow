# GateFlow Day 1 handoff

## Acceptance

Day 1 is complete. Two healthy Java 21 gateway replicas proxy to two mock upstreams, verify API keys and JWTs, and use Redis as a single quota authority. The concurrent split burst admitted 12 requests and returned 22 quota rejections across the two replicas. The smoke suite verified upstream failure, circuit recovery and fail-closed Redis behavior.

## Run and evidence

```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp -Predis-it clean verify
python demo/manage.py up
python demo/manage.py smoke --faults
```

Thirty standard tests and two Redis integration tests passed. The Java 21 image build, Compose configuration, localhost health and Prometheus-format scrape checks passed. See [the execution record](../evidence/2026-12-22.md) for commands, observed totals, the initial failure and the recovery. Throughput benchmarks and the hosted CI run remain pending.

## Files

| Area | Files |
| --- | --- |
| Local setup | `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/`, `Dockerfile`, `compose.yaml`, `demo/` |
| Request flow | `GatewayConfig.java`, `RouteTable.java`, `GatewayHandler.java`, `RequestAuthentication.java`, `ProxyHeaders.java` |
| Quota and resilience | `RedisTokenBucket.java`, `token-bucket.lua`, `RoundRobin.java`, `Upstream.java`, `ProxyClient.java` |
| Verification | `src/test/`, `src/redis-it/`, `.github/workflows/ci.yml`, `docs/evidence/` |
| Developer references | `README.md`, `STATUS.md`, `docs/implementation.md`, `docs/architecture.md`, `docs/ADRs/` |

## Local implementation commits

- `423b16e` — Scaffold Java 21 reactive gateway.
- `a10c85a` — Add authenticated proxy and distributed quota.
- `7ca96e8` — Verify the two-replica Compose demo and fault recovery.

## Day 2 checkpoint on December 23

Start with the clean verification commands above. Finish Prometheus and Grafana provisioning and verify a real scrape. Run the direct-upstream, single-gateway, and dual-gateway benchmarks using a separate quota configuration. Save raw measurements and report the sample count, HTTP errors and percentiles. Complete the demo recording and portfolio documentation after checking the evidence. Keep optional caching, least connections, sliding windows, and dynamic route updates behind the P0 evidence gate.

The demo uses a single ephemeral Redis primary, and restarting it resets quotas. Packet loss or a timeout after a Redis write can consume a token without a response. Breaker health is local and passive. The buffered proxy is suited to bounded HTTP/1.1 payloads.

## Interview questions

1. **Why do both replicas share one bucket?** They build the same Redis key from a stable namespace, route label, and verified identity. Redis applies each debit atomically.
2. **How does the bucket refill?** The script measures elapsed milliseconds using Redis time. It adds integer milli-tokens up to capacity and expires the key only when the bucket would refill.
3. **How does GateFlow choose the upstream URL?** It matches the longest route prefix at a slash boundary, chooses a configured origin, and appends the validated raw path and query.
4. **What prevents a POST from being replayed?** Reactor Netty's automatic retries are disabled. The application retry budget allows an alternate only for a bodyless GET or HEAD.
5. **How does Redis failure affect the system?** Requests that require a quota return 503, readiness goes down, and liveness stays up so the gateway can recover as Redis becomes available.
