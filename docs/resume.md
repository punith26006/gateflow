# Resume draft

**GateFlow — Distributed API Gateway & Traffic Management System**

Java 21, Spring Boot WebFlux, Reactor Netty, Redis/Lua, PostgreSQL/R2DBC, Resilience4j, React, TypeScript, Tailwind CSS, Prometheus, Grafana, Docker Compose and k6.

- Built a reactive API gateway with route validation, API-key and JWT authentication, and an atomic Redis token bucket shared across two Java replicas.
- Implemented round robin, least-connections selection, bounded failover and circuit breakers. Verified Redis outage behavior, upstream recovery and single-attempt mutations using integration and fault tests.
- Built a PostgreSQL-backed route control plane and React console for live route management. Tested race-safe writes, invalid proposals, persistent routes and cross-replica activation.

Optional quantitative example using the verified quota check: **admitted 12 of 34 concurrent-burst requests against the shared configured quota, with 22 HTTP 429 responses across the two replicas.** This is a quota invariant, not a scale claim. Keep throughput figures tied to the local k6 topology, load level and recorded error rate.

Repository link and public demo link can be added after publication is approved.
