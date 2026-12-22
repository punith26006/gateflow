# GateFlow final engineering audit

Audit baseline `0e400f6`. Local runs used the Windows 11 Docker Desktop host on December 22, 2026. The final gateway image executes Java 21 and the host tests compile with release 21. Playwright uses the workspace-local Chromium browser. The final audit is isolated from the original demo’s network, ports, credentials, images and PostgreSQL volume.

| Gate | Evidence |
| --- | --- |
| 41-feature traceability | [Canonical feature inventory](../../STATUS.md) |
| Findings and remedial tests | [Source-anchored audit findings](../audit-findings.md) |
| Runtime and builds | [Unit, integration and isolated test commands](../testing.md) |
| Redis, PostgreSQL and proxy faults | [All 15 failure scenarios](../failure-scenarios.md) |
| Performance | [18 final trials and historical 27-trial matrix](../benchmark-results.md) |
| Defensive security | [Checks and limits](../security.md), [OSV before](raw/audit-osv-before.json), [OSV after](raw/audit-osv-after.json) |
| Portfolio materials | [Recorded demo](../demo.md), [interview questions](../interview.md), [resume](../resume.md) |
| Independent study | [30 chapters](../learning/README.md), [source walkthrough](../learning/SOURCE_CODE_WALKTHROUGH.md), [seven-day plan](../learning/STUDY_PLAN.md) |

## Commands and outcome summary

| Command or run | Observed result |
| --- | --- |
| `.\mvnw.cmd -B -ntp '-Dmaven.repo.local=.local/m2' -Predis-it clean verify` before the changes | 43 standard and 2 Redis Testcontainers cases passed, zero failures, errors or skips. |
| Same verification with the SCRAM update and `dependency:list -DincludeScope=runtime` | 44 standard and 2 Redis Testcontainers cases passed, zero failures, errors or skips. [Output](raw/audit-maven.txt) |
| `npm.cmd audit --audit-level=high --no-fund`, then `npm.cmd run build` from `dashboard/` | npm reported zero vulnerabilities in the checked tree, and the TypeScript/Vite build passed. [Advisory output](raw/audit-npm.txt) |
| `actionlint.exe .github/workflows/ci.yml` | Actionlint 1.7.12 static check passed. Hosted workflow execution awaits publication. [Output](raw/audit-actionlint.txt) |
| `python -u benchmarks/run.py .local/audit-policies --policies --vus 10` with the initial audit gateway image | 18 measured trials and resource observations. [CSV](../../benchmarks/raw/final-audit/summary.csv) |
| `.\demo\audit.ps1 -RunId final02 -Record` | Clean Compose build, all nine services up, live smoke and PostgreSQL control suites passed, followed by the distributed scenario suite and two Playwright cases. A follow-up verified a held login loading state and a validation error in the mobile console. Audit teardown completed. [Build](raw/audit-java21.txt), [smoke](raw/audit-smoke.txt), [control](raw/audit-control.txt), [distributed](raw/audit-distributed.txt), [browser](raw/audit-browser.txt), [validation follow-up](raw/audit-browser-validation.txt) |
| `python -u demo/audit_test.py --request-faults-only` in the same isolated project, started from the verified image | Live socket cancellation released the attempt and recorded cancellation. A valid slow POST caused exactly one upstream timeout and HTTP 504. [Output](raw/audit-distributed.txt) |
| `git archive --format=tar 6db9198`, Compose `config --quiet` and Java/dashboard Docker `--target build` against the archive | Independent Java 21 build reran 44 tests and the dashboard built from its lockfile. The source archive used separate generated credentials and no existing `target` or `node_modules`. [Output](raw/audit-archive.txt) |

**Counted final tests.** 44 standard JVM tests, 2 Redis integration tests and 2 Playwright cases passed, with zero failed or skipped in those final suites. Four assertion-driven live scenario invocations also passed. The earlier audit run failed an active-probe transition assertion and was stopped. The final isolated run verified both peers going down and recovering after the bounded DNS configuration and without concurrent benchmark execution. [Initial failure and separate probe diagnostic](raw/audit-probe-diagnostic.txt)

### Observed invariants

- The fresh identity exhausted one quota across ports 18080 and 18081. Redis admitted **12** and denied **22** in 0.237 seconds. Every denied request carried Retry-After.
- Both slow upstream attempts returned gateway 504 in **2.014 seconds**. With both upstreams stopped, the observed sequence was 504, 504, 503, 503. Both peers recovered to live service.
- During Redis loss, both readiness checks returned 503 and liveness stayed up. A PostgreSQL outage instead preserved the warm route snapshot and blocked a cold replica until recovery.
- A conditional write race produced one accepted management action and one 412. Proxy traffic continued during a live edit and both gateways eventually served the new path. The sliding window separately admitted 3 and denied 7 in a split burst.
- Prometheus scraped both replicas. Grafana reached its datasource, and two browser tests checked live configuration, both probes, sign-in failure and a 390-pixel viewport. [Upstream capture](media/audit-upstreams.png), [66-second capture](media/audit-demo.webm).

## Advisory and credential review

The audit checked 129 resolved Maven runtime coordinates with OSV, identified SCRAM 3.2 in the dependency tree and managed both affected artifacts at 3.3. The repeat query returned zero matches. The local PostgreSQL suite verifies ordinary client connectivity and write/recovery behavior. [Published fix](https://github.com/advisories/GHSA-p9jg-fcr6-3mhf)

The public npm and OSV results are point-in-time advisory checks. No comprehensive container image scan was completed. The token-pattern and exact generated-value checks covered the local Git history and audited logs without disclosing credential contents. The HTTP/security review checked functional and defensive behavior and did not attempt exploit reproduction.

## Publication

At this audit checkpoint the inventory recorded **38 verified**, **1 implemented but unverified** (hosted CI), **1 partial** (defensive security verification scope), and **1 deferred** (publication). The [Day 1 closeout](../handoff/DAY_1.md) records the later functional security regressions and the current count. The broader security review limits above still apply. The later [Day 1 closeout](../handoff/DAY_1.md) records the public MIT release and the successful hosted workflow jobs.
