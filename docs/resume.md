# Resume draft

**GateFlow — Distributed API Gateway & Traffic Management System**

Java 21, Spring Boot WebFlux, Reactor Netty, Redis/Lua, PostgreSQL/R2DBC, Resilience4j, React, TypeScript, Tailwind CSS, Prometheus, Grafana, Docker Compose and k6.

- Built a Java 21 and Spring WebFlux gateway with API-key and JWT authentication. Verified that two replicas sharing a Redis/Lua quota admitted 12 of 34 requests and returned HTTP 429 for the other 22 in a local burst test.
- Implemented round robin, least-connections selection, bounded failover and circuit breakers. Verified Redis outage behavior, upstream recovery and single-attempt mutations using integration and fault tests.
- Built a PostgreSQL-backed route control plane and React console for live route management. Tested race-safe writes, invalid proposals, persistent routes and cross-replica activation.

Optional quantitative example using the verified quota check: **admitted 12 of 34 concurrent-burst requests against the shared configured quota, with 22 HTTP 429 responses across the two replicas.** This is a quota invariant, not a scale claim. Keep throughput figures tied to the local k6 topology, load level and recorded error rate.

Repository: [GateFlow on GitHub](https://github.com/punith26006/gateflow). The live demo URL remains pending.

## Kubernetes variant

- Packaged a Java 21 WebFlux gateway for Kubernetes with Helm, resource-aware autoscaling, health probes, a disruption budget, and private application metrics.
- Verified one Redis/Lua quota across four gateway pods. A 24-request burst admitted 12 and returned 12 HTTP 429 responses, and the fault suite checked upstream, gateway pod and Redis recovery.
- Measured a full Kubernetes rollout at 15 scheduled requests/s with k6. All 2,326 issued requests returned HTTP 200, with no dropped iterations and 22.93 ms p95 on local kind. A separate overloaded trial recorded 185 unexpected errors. [Evidence](evidence/KUBERNETES.md)

## Concise description

GateFlow is a local, reactive HTTP API gateway with two replicas, a shared Redis quota, an R2DBC/PostgreSQL route control plane, circuit-aware routing and a React administration console.

## GitHub project description

GateFlow shows how to enforce one request quota across two HTTP gateway processes and update their routing policy while they serve traffic. Each replica validates authentication, reads a local immutable route snapshot and coordinates admissions through Redis Lua. Operators change persisted routes through a version-checked PostgreSQL management endpoint or React console. Compose provides deterministic upstreams, Prometheus, Grafana and a private database network. The repository documents test boundaries, carries raw k6 runs, and includes a local demonstration.

## 30-second introduction

I built GateFlow to learn the mechanics inside a small API gateway. Two Java WebFlux replicas share an atomic Redis quota. They route traffic through bounded upstream attempts and a circuit breaker. A PostgreSQL control plane lets an administrator version and change the active routes without a restart. I verified the invariants with local failure tests and explain throughput alongside errors.

## Two-minute explanation

Start at the HTTP boundary. The gateway bounds concurrent work, matches the longest route prefix, validates the configured credential mode and derives a rate-limit identity. Redis Lua performs a whole decision atomically. A request already above quota stops there with 429. Otherwise the gateway picks a configured peer and obtains breaker permission. Only a bodyless GET or HEAD can try an alternate. A POST can have taken effect even when no response came back.

The control plane uses one versioned PostgreSQL document. The administration API validates a whole change and uses an expected revision to prevent competing edits from silently overwriting each other. Each replica polls and atomically activates a valid snapshot. While PostgreSQL is unavailable a warm process can use its previous snapshot, and a cold process cannot start serving from it.

In local tests, one fresh quota burst sent to the two ports admitted 12 and denied 22. That verifies the shared limit. k6 results report successful throughput and errors, including overloaded high-VU trials. The repository is designed for a controlled localhost demo.

## Five-minute technical walkthrough

| Time | Discuss |
| --- | --- |
| First minute | Draw two gateways, both upstreams, and the two separate datastore roles. |
| 1–2 minutes | Trace auth, quota, cache and transport using [the source walkthrough](learning/SOURCE_CODE_WALKTHROUGH.md). |
| 2–3 minutes | Explain the atomic Lua transition, burst semantics and distributed quota fixture. |
| 3–4 minutes | Show expected-revision writes, last-valid snapshots and the cold/warm outage evidence. |
| 4–5 minutes | Compare latency, success RPS and errors and name the limitations of a single-machine run. |

## System design explanation

The gateway keeps request routing available without a per-request PostgreSQL read. Redis is the distinct consistency boundary for quotas, and local circuits and caches avoid requiring centralized coordination for upstream selection. For a larger system I would decide quota consistency and availability per region, replace the local trust perimeter with managed TLS and administrator identity, and instrument actual failure domains before scaling replicas.

The [benchmark results](benchmark-results.md) are local observations. Any numeric resume statement should include the tested workload and distinguish the quota invariant from request throughput.
