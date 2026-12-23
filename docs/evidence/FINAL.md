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

At this audit checkpoint the inventory recorded **38 verified**, **1 implemented but unverified** (hosted CI), **1 partial** (defensive security verification scope), and **1 deferred** (publication). The [Day 1 closeout](../handoff/DAY_1.md) records the later functional security regressions, the public MIT release, and the successful hosted workflow jobs.

## December 23 independent verification

The audit started from local `e2d4871` and public `11559e7`. Both commits had Git tree `d9d6849`. The Windows host used Temurin 25.0.2 to compile for Java 21, Python 3.13.15, Node 24.15.0, Docker Engine 29.9.1 and Compose 5.6.0. GitHub ran the Java tests on Java 21. See the [Day 2 handoff](../handoff/DAY_2.md) for the local changes and remaining checks.

| Verification | Observed outcome |
| --- | --- |
| `mvnw.cmd -o -B -ntp -Predis-it clean verify` with the project Maven cache | 44 Surefire and 2 Testcontainers Redis tests passed. Zero failed or skipped. The first JVM-only call timed out on the proxy test's ordinary warm-up request during local tool startup. The clean isolated rerun passed the existing assertions. |
| `demo/audit.ps1 -RunId day2archive` | Clean temporary source archive, build and start, smoke and outage checks, PostgreSQL control suite, distributed suite, two Chromium cases and scoped teardown passed. Docker had rejected the earlier OneDrive build context with `invalid file request Dockerfile`. |
| [15-scenario matrix](../failure-scenarios.md) | Passed across the live smoke, control and distributed suites and the JVM breaker assertions. The checks exercised both replicas' shared quota, invalid control writes, Redis and PostgreSQL recovery, both upstreams, gateway restart, cancellation and a timed-out POST with exactly one attempt. |
| Browser regression and clean dashboard image | The added test failed against the original dashboard when an earlier sign-in's delayed write closed the current editor. After a clean image build, all three Chromium tests passed. The real write remained committed. [Selected test output](raw/day2-independent.txt) |
| Final isolated Compose rerun | After updating Nginx, `demo/audit.ps1 -RunId day2containers` rebuilt the local dashboard and passed startup, smoke, PostgreSQL control, distributed faults and all three browser cases. It stopped the isolated project. |
| Public GitHub `main` | Public MIT repository confirmed. Both the hosted [`verify` job](https://github.com/punith26006/gateflow/actions/runs/51229885544/job/158240339264) and [`compose` job](https://github.com/punith26006/gateflow/actions/runs/51229885544/job/158240338947) passed on `11559e7`. |
| Production hosted preflight | The [verification-only dispatch](https://github.com/punith26006/gateflow/actions/runs/51230983675) passed its production Compose rehearsal on `11559e7`. GitHub skipped the VM job. |
| Hardened production rehearsal | The updated Nginx and shared Python images passed the private networking, trusted HTTPS, read-only catalog and status checks. The expected certificate trust failure triggered rollback. The previous image tags and HTTPS checks passed again. [Deployment results](DEPLOYMENT_PREP.md#december-23-hardened-image-rehearsal) |
| Supply chain | OSV returned zero matches for 129 resolved Maven runtime coordinates. npm audit reported zero vulnerabilities in the dashboard lockfile. Trivy reported zero high or critical findings for the four rebuilt GateFlow production application images. The earlier edge and admin scans each had 39 such package-advisory rows, and the status image had nine. [Image IDs and counts](raw/day2-independent.txt) |
| Git history and exclusions | The scan compared known generated values and credential, email and user-path patterns without printing matches' contents. No matching blobs or sensitive paths in the original local or public history. The original local 19 commits still contain private commit identities. The fresh public clone's 19 commits and 405 unique blobs had zero configured findings. |
| Documentation and recording | Checked local links in the README, tracker, interview guide and the 30 chapters. The original audit recording contains a 66.2-second VP9 stream. Helm development lint, Terraform formatting and Actionlint passed. |

The new shared-quota burst admitted **12** and denied **22** across ports 18080 and 18081 in **0.393 s**. Every denial included the expected retry delay. The slow two-attempt GET returned 504 in **2.022 s**, and stopping both upstreams yielded **504, 504, 503, 503**. The PostgreSQL test confirmed that warm replicas continue with their last committed policy and cold replicas wait for a snapshot. The sliding-window scenario admitted **3** and denied **7**. The two non-faulted browser cases used real route and metrics data.

The final automated count is **49 passed, 0 failed, 0 skipped** across the JVM, real Redis and final browser suites. An initial JVM warm-up failure and the deliberately failing pre-fix browser test are recorded separately. The [benchmark report](../benchmark-results.md#december-23-overload-diagnosis) preserves the 12 new raw trial results and the scope of inference from the earlier 100-VU errors.
