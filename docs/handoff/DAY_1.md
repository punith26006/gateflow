# GateFlow Day 1 execution report

December 22, 2026, IST. The final schedule brings gateway, quota, resilience, observability, control-plane and portfolio implementation into Day 1. All 29 application and infrastructure items are verified locally. See the [41-item inventory](../../STATUS.md) for acceptance criteria, source files, evidence and limits for every item.

## Completion

| Category | Verified | Evidence |
| --- | ---: | --- |
| Core gateway | 7/7 | Java 21 WebFlux, bounded forwarding, route snapshots, API keys, JWT and input/header controls |
| Distributed rate limiting | 6/6 | Redis Lua token bucket and sliding window, one two-replica budget, identity separation and fail-closed recovery |
| Traffic management and resilience | 7/7 | Round robin, least connections, direct probes, circuit state, deadlines, safe read failover and bounded retry |
| Performance and observability | 6/6 | Local cache, Prometheus, Grafana, Compose and repeatable k6 comparisons |
| Advanced | 3/3 | Live route revisions, reactive PostgreSQL control plane and browser-tested dashboard |
| Testing and delivery | 12/12 | JUnit, Redis Testcontainers, concurrency, defensive security, failure tests, hosted CI, diagrams, docs, interview, resume, demo and public publication |

**41/41 verified.** The [public repository](https://github.com/punith26006/gateflow) is available under the [MIT License](../../LICENSE). The [hosted push run](https://github.com/punith26006/gateflow/actions/runs/51037966919) passed and the [manual hosted run](https://github.com/punith26006/gateflow/actions/runs/51037971450) completed with both jobs successful. Additional spending was ₹0.

Day 1 verifies the functional security contract for the local deployment. The broader independent audit still has limits documented in the [security review](../security.md), including HTTP parser coverage and runtime image advisory coverage.

## Public release review

The public branch preserves the twelve Day 1 commits' tree contents, messages, dates and topology with approved no-reply metadata. The original local commits remain in the local repository. An anonymous clone verified the public branch and passed the privacy and credential scan for all 13 commits present at initial publication.

| Check | Result |
| --- | --- |
| Git history | The pre-review baseline `a3d114e` had 12 reachable commits and 322 distinct file blobs. The scan found no known generated credentials, common secret-token patterns, sensitive filenames, or private home and workspace paths in file contents. All 12 commits contain a personal email in author or committer metadata. The original identity metadata was excluded from the public branch. |
| Environment exclusions | `git check-ignore` confirmed that `.env`, `.env.local`, `.env.production`, generated credentials, and build and browser output are ignored. The tracked `.env.example` leaves all five credential values blank. |
| Portfolio presentation | README startup and documentation links were checked. All ten architecture and data diagrams rendered in Chromium. Reported metrics were recomputed from the 18 policy rows and 27 historical rows, including the 100-VU error rates. Both demo recordings and all three screenshots were inspected. The recordings show the local dashboard with masked sign-in, and their metadata contains no location or author field. |
| License and bundled assets | The approved MIT license covers GateFlow’s original code and documentation. The bundled Maven Wrapper scripts match Apache's checksummed 3.3.4 release templates after version substitution. Their [Apache 2.0 license](../../third-party/maven-wrapper/LICENSE) and [upstream notice](../../third-party/maven-wrapper/NOTICE) are included. The screenshots and silent recordings were made from the local demo. No third-party media is bundled with them. |
| Hosted CI | The [initial manual run](https://github.com/punith26006/gateflow/actions/runs/51037194397) exposed a cold Docker build failure. The pinned build image lacked `unzip`, so Maven Wrapper downloaded its tarball fallback while the configured digest covered the ZIP. Adding `unzip` to the build stage preserved digest verification. The corrected commit `90352e7` passed the [hosted push run](https://github.com/punith26006/gateflow/actions/runs/51037966919) and [manual hosted run](https://github.com/punith26006/gateflow/actions/runs/51037971450). Both [`verify`](https://github.com/punith26006/gateflow/actions/runs/51037971450/job/157578564428) and [`compose`](https://github.com/punith26006/gateflow/actions/runs/51037971450/job/157578564077) succeeded on standard GitHub-hosted Linux runners. |

On the corrected hosted run, 44 JVM tests, two Redis Testcontainers tests, and two Chromium tests passed. The hosted two-gateway burst admitted 12 and rejected 22 in 0.155 seconds. The frontend build succeeded. The integration job passed the Redis Testcontainers profile, the Compose smoke, control-plane and distributed fault suites, Chromium end-to-end tests, and Compose teardown. GitHub emitted non-blocking deprecation annotations for the workflow’s Node.js 20 action versions.

## Actual tests and live outcomes

| Check | Result |
| --- | --- |
| Maven Wrapper clean verification with the Redis integration profile | 44 JVM and 2 Redis Testcontainers tests passed. Zero failures, errors or skips. [Maven output](../evidence/raw/day1-closeout-maven.txt) |
| Java 21 production image and dashboard build | Clean archive build passed. The Java image ran the 44 JVM tests and the TypeScript/Vite dashboard built from its lockfile. |
| Browser | 2 Chromium cases passed in 9.1 seconds, including authentication, route CRUD, validation, mobile layout and live metrics. |
| Isolated Compose | `./demo/audit.ps1 -RunId day1final` exited 0 after all nine services became healthy, all three live suites and the browser suite passed, and the isolated stack stopped. |
| Workflow | Actionlint 1.7.12 passed locally. The [manual hosted run](https://github.com/punith26006/gateflow/actions/runs/51037971450) verified both GitHub-hosted jobs. |

The counted JVM, Redis and browser suites total **48 passing tests**. The live scripts covered **15 failure and recovery scenarios**. In the fresh two-gateway burst, Redis admitted **12** requests and rejected **22** with HTTP 429 in **0.177 seconds**. Client cancellation released its upstream attempt, and a slow POST produced one upstream attempt and HTTP 504. See the [Day 1 Compose output](../evidence/raw/day1-closeout-compose.txt), [release evidence](../evidence/FINAL.md) and [failure matrix](../failure-scenarios.md).

## Benchmarks

The policy matrix ran 18 k6 trials at 10 VUs, three per case. Each used 10 seconds of warm-up and 30 seconds of measured traffic. The table shows median successful RPS and median p95 across each case's three trials. Cumulative traffic was **560,142 requests**, with zero measured errors or HTTP 429 responses. The quota test is separate and deliberately reaches the limit.

| Case | Successful RPS | p95 |
| --- | ---: | ---: |
| Direct upstream | 187.37 | 59.94 ms |
| Single gateway | 342.47 | 59.88 ms |
| Dual gateway, token bucket and round robin | 627.27 | 57.21 ms |
| Dual gateway, sliding window and round robin | 649.33 | 56.84 ms |
| Dual gateway, token bucket and least connections | 382.63 | 57.06 ms |
| Dual gateway, token bucket and hot-key cache | 3,936.27 | 4.70 ms |

Earlier 100-VU tests observed **79.41% errors** through one gateway and **6.50%** through two. The cache result reflects a repeated, deliberately hot GET on a single local host. See the [benchmark report](../benchmark-results.md) for raw JSON and CSV, CPU and memory samples, methodology and environment.

## Defects fixed

- Cache entries now key on headers actually forwarded and the current route revision. An origin freshness directive is usable only if the response policy retains it.
- Admission rejections now contribute a bounded overload metric. Independent direct upstream probes distinguish service reachability from request-driven breaker state.
- The isolated fault helper uses its own images, ports, network, credentials and PostgreSQL volume. Bounded DNS caching helps reconnect to restarted services. An initial probe-transition check failed under concurrent benchmark load and passed in a later isolated run.
- The two transitive SCRAM artifacts now resolve to fixed version 3.3. The repeated Maven advisory query returned zero matches across the 129 inspected runtime coordinates, and PostgreSQL connectivity and recovery passed.

The [audit findings](../audit-findings.md) contain source anchors, severity and verification. The earlier [foundation execution log](../evidence/2026-12-22.md) preserves its original test totals and failures.

## Repository structure

| Path | Purpose |
| --- | --- |
| `src/main/java/com/gateflow/` | Gateway pipeline, authentication, quotas, balancing, resilience, metrics and PostgreSQL control API |
| `src/main/resources/` | Validated startup configuration and Redis Lua scripts |
| `src/test/`, `src/redis-it/` | JVM and real Redis tests |
| `dashboard/` | React, TypeScript and Tailwind console, nginx configuration and Playwright cases |
| `compose.yaml`, `Dockerfile`, `infra/` | Local services, runtime image, PostgreSQL schema and monitoring provisioning |
| `demo/` | Mock upstreams, local lifecycle, smoke, control and fault suites |
| `benchmarks/` | k6 runner, benchmark configuration and raw measurements |
| `docs/`, `STATUS.md` | Architecture, API, handoffs, evidence, study guides and feature inventory |
| `.github/workflows/ci.yml` | Fast verification and manually triggered Compose integration workflow |

## Start and verify

Open Docker Desktop with Linux containers. Run these PowerShell commands from the repository root. The first command builds the app and starts the nine local services. The other commands verify Compose configuration and the public route. The dashboard uses the generated administrator token stored under ignored `.local/`.

```powershell
python demo/manage.py up
docker compose --env-file .local/demo.env config --quiet
Invoke-RestMethod 'http://127.0.0.1:8080/api/catalog'
Invoke-RestMethod 'http://127.0.0.1:9091/actuator/health/readiness'
```

| Service | Local addresses |
| --- | --- |
| Gateways | [8080](http://127.0.0.1:8080/api/catalog) and [8081](http://127.0.0.1:8081/api/catalog) |
| Readiness | [9091](http://127.0.0.1:9091/actuator/health/readiness) and [9092](http://127.0.0.1:9092/actuator/health/readiness) |
| Administration dashboard | [3001](http://127.0.0.1:3001) |
| Metrics and dashboards | [Prometheus 9090](http://127.0.0.1:9090) and [Grafana 3000](http://127.0.0.1:3000/d/gateflow) |

Use `python demo/manage.py down` to stop the demo while retaining PostgreSQL data. To run the outage scenarios against a separate stack, install the local Chromium browser as described in [deployment](../deployment.md) and use a fresh run ID.

```powershell
.\mvnw.cmd -B -ntp -Predis-it clean verify
.\demo\audit.ps1 -RunId review01
```

The [demo guide](../demo.md) includes the actual 66-second recording and a five-minute walkthrough. The [learning guide](../learning/README.md), [source walkthrough](../learning/SOURCE_CODE_WALKTHROUGH.md), [50 interview Q&As](../interview.md) and [resume draft](../resume.md) are available offline.

## Local commits

| Commit | Delivery |
| --- | --- |
| `423b16e` | Java 21 WebFlux scaffold and Maven Wrapper |
| `a10c85a` | Authenticated proxy, distributed quota and traffic policies |
| `7ca96e8` | Two-replica Compose smoke and fault verification |
| `beff9e6` | Original foundation evidence |
| `f07139a` | Prometheus, Grafana and k6 baseline |
| `e173757` | Persistent live routes and administration dashboard |
| `0e400f6` | Release verification and original benchmark report |
| `6db9198` | Policy hardening and audit isolation |
| `bafc367` | Learning guide, interview preparation and resume |
| `c4a4748` | Release evidence and policy benchmark matrix |
| `dee5cf5` | Two-replica authorization and management exposure regressions |

Find the report commit with `git log -1 -- docs/handoff/DAY_1.md`.

## December 23 independent audit and study

- Repeat clean-build and fault verification from a fresh checkout. Investigate any timing variance in health, cancellation or quotas.
- Review defensive controls, dependency and runtime image inventory, and evidence for coverage limits. Keep the local HTTP and one-host scope visible in release materials.
- Recheck benchmark variability and overload behavior with recorded simultaneous resource samples before interpreting high-load results.
- Refine documentation and demo presentation against the measured results. Work through the [two-hour walkthrough and study plan](../learning/STUDY_PLAN.md).
- Review the recorded hosted CI results alongside the independent audit. No application feature implementation is scheduled for December 23.

### Five interview checkpoints

1. **Why do both gateways share one bucket?** Both build the Redis key from the same namespace, route and verified identity, and Redis serializes each Lua debit.
2. **Why can a warm replica serve during a database outage?** It already has a validated immutable snapshot. A cold replica has no persisted snapshot to serve.
3. **What prevents a slow POST from being replayed?** Reactor Netty transport auto-retry is off. The application permits one alternate attempt only for eligible bodyless GET or HEAD requests.
4. **How can a probe and breaker disagree?** A probe checks direct reachability on a configured path. A breaker captures outcomes from actual proxied traffic.
5. **What does cached p95 measure here?** The p95 is the median of three measured trial percentiles for one repeatedly requested cacheable representation on the local fixture.
