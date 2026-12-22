# GateFlow Day 2 verification

The expanded scope was implemented and tested locally on December 22, 2026. The machine and original Java 21, Redis and Docker version checks are recorded in the [Day 1 evidence](2026-12-22.md). Both replicas in the expanded Compose stack use the Java 21 image. The host Maven test command also compiled with release 21. The dashboard used Node 24 and the committed npm lockfile. Playwright used its project-local headless Chromium.

| Check | Command | Result |
| --- | --- | --- |
| Java 21 runtime image | `python -u demo/manage.py up` | Maven compiled for Java 21 and ran the complete standard suite before packaging. Compose ran both gateways, two upstreams, Redis, PostgreSQL, Prometheus, Grafana and the dashboard. [Build output](raw/day2-java21.txt) |
| Maven and real Redis integration | `.\mvnw.cmd -B -ntp '-Dmaven.repo.local=.local/m2' -Predis-it clean verify` | 43 standard tests and two Testcontainers Redis tests passed with zero failures, errors or skips. [Output](raw/day2-maven.txt) |
| Data-plane and observability smoke | `python -u demo/manage.py smoke --faults` | Proxy, authentication, header policy, shared limiter, timeout, recovery and observability passed. [Output](raw/day2-smoke.txt) |
| Control plane and optional policies | `python -u demo/control_test.py` | Authenticated CRUD, invalid proposals, a concurrent update race, PostgreSQL failure and persistence, sliding window, and cache behavior exercised. [Output](raw/day2-control.txt) |
| Dashboard build and browser test | `npm ci`, `npm run build`, `npm test` from `dashboard/` | Playwright created, edited, disabled, enabled and deleted a route and checked proxy behavior on both replicas. It also inspected actual upstream state. [Output](raw/day2-browser.txt) |
| Npm public advisory check | `npm audit --audit-level=high --no-fund` from `dashboard/` | npm reported zero known vulnerabilities in the locked dashboard dependency tree at the time of the check. |
| Dashboard recording | `GATEFLOW_VIDEO=1` during the Playwright run | Recorded a 66.96-second VP9 WebM. The screenshot and recording show a temporary route removed by the test. [Recording](media/gateflow-demo.webm), [screenshot](media/gateflow-dashboard.png) |
| k6 matrix | `python -u benchmarks/run.py .local/day2-benchmark` | See the [benchmark report](../../benchmarks/README.md) for pinned images, timings, CPU and memory samples, request status counts and raw results. |
| Clean source archive | `git archive --format=tar e173757`, then Compose `config --quiet`, Java `docker build --target build` and dashboard `docker build --target build -f dashboard/Dockerfile` against the extracted source | Generated separate credentials and validated Compose. The Java 21 build reran 43 tests and the dashboard production build succeeded. [Output](raw/day2-archive.txt) |

## Failure and correctness evidence

- Simultaneous writes using the same revision reached both gateway instances. One replaced the PostgreSQL record, and the other got 412. Both replicas served the winning route and rejected the old path.
- Unknown upstreams, reserved paths, duplicate prefixes, unknown JSON properties and incompatible cache policies were rejected before activation. The route revision remained unchanged.
- A PostgreSQL outage failed management reads and writes with 503. A warm gateway held the previous configuration and a cold gateway returned 503 until it loaded a persisted snapshot. Recreating PostgreSQL with its named volume kept the route and both gateways converged.
- The Redis sliding window admitted 3 and rejected 7 requests in a split ten-request test. The deterministic Lua fixture checked same-timestamp arrivals, the inclusive cutoff removal, capacity, millisecond TTL and backward clock behavior.
- Cache tests verified hits, misses, raw-query separation, language variants, authentication and cookie exclusions, restrictive origin metadata and expiration.
- The last live P0 smoke observed 12 admissions and 22 HTTP 429 responses in 0.677 seconds across both replicas. Both slow upstreams produced a gateway 504 in 2.049 seconds. It also verified open circuits, upstream recovery and fail-closed Redis behavior.

During implementation, an overloaded route constructor prevented Spring Boot from binding YAML. Explicit canonical constructor binding fixed startup and is now covered by a JVM regression test. Under concurrent host work, an early proxy test timed out during fixture setup. The regression fixture now uses a longer upstream delay with an independently bounded test-path timeout, while the Compose smoke keeps the application’s configured deadlines.

A warm gateway failed to reconnect after recreating PostgreSQL while a cold peer resolved the updated endpoint. The local stack now provides PostgreSQL with a dedicated internal network and a stable service address during recreation. The expanded cold-and-warm recovery test passed after that change. The k6 reporter also gained resume support and records one boundary observation whose classification was interrupted.
