# Implementation checklist

- [x] Read the project guide and inspect the workspace and tools.
- [x] Build WebFlux on Java 21 with a pinned Maven wrapper and CI.
- [x] Run Redis, two gateway processes, and two deterministic upstreams with Compose.
- [x] Validate startup YAML and implement longest-prefix proxy routing.
- [x] Authenticate API keys and signed JWTs and rebuild trusted request headers.
- [x] Verify a shared atomic Redis token bucket under concurrent requests.
- [x] Verify round robin, breakers, deadlines, and safe GET/HEAD failover.
- [x] Run clean build, security checks, failure tests, and topology smoke tests.
- [x] Record Day 1 evidence, review local commits, and write the handoff.
- [x] Complete delivery evidence, benchmark, and portfolio documentation.
- [x] Verify versioned PostgreSQL route management and the React console on both replicas.
- [x] Run the expanded quota, cache, balancing and database outage scenarios.

| Risk | Response |
| --- | --- |
| Docker backend initially stopped | Start the installed backend and verify the topology. Record any unresolved runtime issue in evidence. |
| Host JDK is 25 | Compile with Java 21 release settings and execute the delivery build on Java 21 in Docker and CI. |
| Aggregate request and response buffers | Cap each buffer and use an admission limit to bound simultaneous allocations. |
| Retrying a state change | Explicitly disable implicit client retries. Allow one alternate attempt for bodyless GET/HEAD only. |
| Redis unavailability | A bounded command timeout and a fail-closed 503 protect the quota invariant. |
| Time budget | Complete and verify P0 before optional caching, sliding windows, or least connections. |
