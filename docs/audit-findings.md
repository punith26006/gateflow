# Code review findings

Review baseline `0e400f6`. The audit concentrates on data disclosure, correctness across both replicas, failure recovery, and evidence quality.

| ID | Severity | Finding and source | Validation and disposition |
| --- | --- | --- | --- |
| A1 | Medium | [ResponseCache.forward](../src/main/java/com/gateflow/proxy/ResponseCache.java) keyed selected headers before sanitization, and cache reuse did not explicitly follow the active generation. [ProxyClient.exchange](../src/main/java/com/gateflow/proxy/ProxyClient.java) evaluated freshness metadata from the raw upstream map. | Cache keys use effective forwarded representation headers and revision. Origin freshness is usable only when permitted metadata survives the response filter. JVM regressions cover key separation and origin rules, and the live cache suite covers safe behavior. |
| A2 | Medium | [AdmissionFilter.filter](../src/main/java/com/gateflow/proxy/AdmissionFilter.java) emitted its 503 before route instrumentation, undercounting traffic during overload. | A bounded `admission` dimension now captures those requests. Fill the semaphore with test publishers, assert the 503 and timer count, then cancel one and assert another request is admitted. |
| A3 | Medium | [GatewayMetrics.watch](../src/main/java/com/gateflow/proxy/GatewayMetrics.java) had a passive circuit gauge but no independent direct upstream probe, which made idle service reachability unverifiable. | The local demo now probes configured origins by bounded HEAD and exports that result separately. The audit stops upstreams individually and checks both probe directions and continued service. The smoke failure suite still tests request-driven circuits. |
| A4 | Medium | [Demo Compose invocation](../demo/manage.py) pinned every run to the regular project and same generated credentials, so using it for audit faults could affect the existing demo. | The audit helper uses a dedicated name, tags, credentials, ports and PostgreSQL volume. It restores the caller’s environment and stops only its temporary Compose namespace. Verify the regular stack remains running separately. |
| A5 | Low | [Benchmark summary](../benchmarks/run.py) recorded latency percentiles but omitted averages and policy comparison trials. | Add measured averages, HTTP 503 and cache-hit counts, and named sliding-window, least-connections and caching cases with raw results. |
| A6 | Low | [Transport defaults](../src/main/java/com/gateflow/config/NettyLimits.java) relied on implicit duplicate-length handling, and stale positive name resolution could outlast a demo service restart. | Explicitly configure duplicate content-length policy and bound endpoint DNS TTL in both clients. Review the pinned transport defaults, run normal framing/body-limit regression checks and recheck controlled stop/recovery. This is hardening rather than a reproduced parser defect. |
| A7 | High advisory | The original [Maven runtime graph](../pom.xml) resolved `com.ongres.scram:scram-client` and `scram-common` at 3.2. OSV matched both to GHSA-p9jg-fcr6-3mhf. | Manage both at the published fixed 3.3 version, confirm resolution in Maven, rerun the dependency scan, and verify normal PostgreSQL connectivity through the control suite. This validates dependency remediation and functional compatibility. [Published advisory](https://github.com/advisories/GHSA-p9jg-fcr6-3mhf) |

Baseline locations at commit `0e400f6` are `ResponseCache.java:42`, `AdmissionFilter.java:25`, `GatewayMetrics.java:32`, `demo/manage.py:65` and `benchmarks/run.js:22`. The links in the table refer to the audited current files. Reproduce the non-security behavior with the test class or isolated script named in the corresponding row and compare assertions with [the final evidence](evidence/FINAL.md).

## Reviewed limitations

- Redis scripts perform atomic bounded state transitions. In a timeout, cancellation or failover after a write, the caller cannot infer that external state was rolled back.
- PostgreSQL writes use one conditional UPDATE with bind parameters. A monotonic validated snapshot avoids partial activation, but peers can briefly observe different revisions.
- Data-plane buffering is byte bounded, and Reactor event loops are kept on reactive I/O. JVM and Docker observations are not a formal leak proof. The runtime has no public edge-grade header slow-client budget.
- Request latency histograms and upstream state are local samples. There is no distributed transaction tying a request metric to a cache hit or database commit.
- Hosted CI execution, public release, generalized protocol attack testing and full container advisory certification are outside this local evidence.

## December 23 follow-up

| Finding | Change and verification |
| --- | --- |
| Nested `.env` files were eligible for Git tracking, and private-key files were eligible for the Docker build context. | Exclude nested local environments and common key formats. Keep `.env.example` available in Git. Confirm exclusions with `git check-ignore` and review the existing public history independently. |
| The public cacheable mock response reflected a request-specific demo header. | Make the cacheable fixture representation independent of that header. The live control audit sends two header values for one key and checks the response body is identical. |
| Pending dashboard polling or writes could still update React state after sign-out. | Associate async results with the active sign-in. The regression delays an authorized response across sign-out and a new sign-in, with the committed route still visible in the new session. |
| Historical overload summaries did not distinguish admission shedding from unavailable upstreams or client transport failures. | Record steady HTTP outcome counts, per-replica counter deltas and Redis script execution samples. The [diagnostics report](benchmark-results.md) ties observations to the workload and separates client and gateway measurement windows. |
| The earlier pinned edge and admin images each had 39 high or critical package-advisory rows. The status image had nine high rows. | Use a fixed slim Nginx base and upgrade signed Alpine packages. Use a patched, standard-library Python image for the status worker and both production mock upstreams. All four rebuilt application images had zero high or critical rows in the repeat Trivy scan. The full local HTTPS and rollback rehearsal passed. [Evidence](evidence/raw/day2-independent.txt) |
