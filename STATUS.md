# GateFlow status

Day 1 foundation and resilience checkpoint for December 22, 2026. See the [execution evidence](docs/evidence/2026-12-22.md) and [handoff](docs/handoff/DAY_1.md).

| Feature | Status | Verification |
| --- | --- | --- |
| Java 21 WebFlux and five-service Compose topology | VERIFIED | Java 21 container build, both healthy replicas, local management ports |
| Reverse proxy and immutable route validation | VERIFIED | JVM and live HTTP tests for routes, request forwarding, header filtering, status and byte limits |
| API-key and JWT authentication | VERIFIED | Valid and invalid credentials, signature and algorithm checks, issuer, audience, expiry, duplicate credentials, and identity forwarding |
| Shared Redis token bucket | VERIFIED | Deterministic Lua fixtures, Redis Testcontainers tests and simultaneous requests to both replicas |
| Round robin and circuit breakers | VERIFIED | Concurrent balancing unit test, open and half-open tests, Compose upstream stop and recovery |
| Bounded deadlines and safe failover | VERIFIED | Slow upstreams, alternate selection, failover budget and single-attempt mutation tests |
| Actuator health and Prometheus-format metrics | VERIFIED | Local management endpoints, readiness during Redis failure, and metrics response on each replica |
| GitHub Actions workflow | IMPLEMENTED_NOT_VERIFIED | Equivalent checks executed locally. GitHub-hosted jobs require authorized publication. |
| Dedicated Prometheus and Grafana services | DEFERRED | Day 2 delivery |
| Repeatable throughput benchmark and quantitative report | DEFERRED | Day 2 delivery |
| Sliding window, least connections, caching, dynamic control plane | DEFERRED | Optional after P0 delivery evidence |

Redis starts without persistence in the demo. A restart resets quota state. Circuits are per gateway process, and they derive health from live proxy attempts. The project runs a controlled HTTP/1.1 demo on localhost.
