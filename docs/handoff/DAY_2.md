# GateFlow Day 2 audit and learning handoff

December 23, 2026 IST. The audit continued from local `e2d4871`, whose tree matched public `11559e7`. All new changes were kept local. The review and replays used local tools and standard GitHub Actions for the public repository. Additional spending was ₹0.

## Verification totals

| Scope | Result |
| --- | --- |
| Original deliverables | **41/41 verified**. See the [feature-by-feature tracker](../../STATUS.md). |
| Deployment deliverables | **8/10 verified**, with hosted deployment and the public URL pending. Local production images, private networking, edge routing, HTTPS and rollback were exercised. |
| Kubernetes and infrastructure | **14/15 verified**. The managed cluster and public ingress remain deferred. [Kubernetes evidence](../evidence/KUBERNETES.md) |
| Automated suites | **49 passed, 0 failed, 0 skipped** in the final runs. This counts 44 JVM tests, two real Redis integrations and three Chromium browser cases once each. |
| Failure matrix | **15/15 covered and passed** across isolated smoke, PostgreSQL control, distributed fault and JVM suites. The hardened dashboard image also passed a fresh isolated Compose and browser rerun. [Scenario-to-test mapping](../failure-scenarios.md) |
| Hosted CI | The public [MIT repository](https://github.com/punith26006/gateflow) passed both jobs in the [full hosted CI run](https://github.com/punith26006/gateflow/actions/runs/51229885544). [Production preflight](https://github.com/punith26006/gateflow/actions/runs/51230983675) also passed on the same public SHA with VM deployment disabled. The local fixes await publication approval. |

## Defects and corrections

- Reproduced a UI race where a delayed authorized write from before sign-out closed the editor in a new sign-in. The active-session guard discards late UI updates. The backend commit remains visible when the administrator signs in again. The regression failed on the original dashboard and passed after the fix.
- Removed the reflected request header from the explicitly public, cacheable mock representation. In the live regression, two fixture header values produced the same cached body with the header value absent.
- Expanded Git and build-context exclusions for environment files, private-key formats and local infrastructure material. The existing local history contains private author metadata. The public history scan found no configured credential, private identity or sensitive-path matches across 19 commits and 405 blobs.
- Replaced the vulnerable edge and admin runtime base and patched the shared Python production runtime. The earlier scan counted 39 high or critical package-advisory rows in each Nginx image and nine in the status image. All four rebuilt application images returned zero high or critical findings. Local HTTPS, private-route checks and rollback passed with the patched images.
- Added request-status breakdowns, gateway and Redis counter deltas, and an isolated benchmark cap override. Kept the earlier raw performance data.
- Worked around Docker's `invalid file request Dockerfile` by exporting the source to a temporary directory outside OneDrive. An initial standalone JVM run timed out on the ordinary warm-up request. The subsequent clean Testcontainers run passed all JVM assertions.

The [selected stdout](../evidence/raw/day2-independent.txt) and [release evidence](../evidence/FINAL.md#december-23-independent-verification) record actual checks. The defensive review includes route validation, credential separation, bounded forwarding, atomic Redis scripts, SQL parameter binding and live snapshot publication. OSV returned zero matches for 129 Maven runtime coordinates. npm audit reported zero vulnerabilities for the dashboard lockfile.

## Performance evidence

The [earlier 10-VU hot-key test](../benchmark-results.md#10-vu-comparison) measured 627.27 successful requests/s and 57.21 ms p95 uncached, and 3,936.27 successful requests/s and 4.70 ms p95 with cache enabled. The [December 23 uncached diagnostics](../benchmark-results.md#december-23-overload-diagnosis) added twelve trials across 10, 50 and 100 VUs with zero HTTP 429s.

| At 100 VUs | Default cap of 64 per gateway | Experimental cap of 112 per gateway |
| --- | --- | --- |
| Single gateway | 1,747.53 successful requests/s, 79.11 ms successful p95, 85.43% errors | 1,962.47 successful requests/s, 94.66 ms successful p95, zero steady errors |
| Two gateways | 2,951.77 successful requests/s, 73.25 ms successful p95, 4.44% errors | 2,296.57 successful requests/s, 103.13 ms successful p95, zero steady errors |

At least 293,431 steady single-gateway 503s at the default cap came from admission shedding. Upstream deadlines and circuit skips also contributed to failing cases. The controlled comparison used one trial per case and recorded higher p95 at the larger cap. Keep the production admission setting at 64 until representative repeat trials establish a safe change. The old 100-VU runs lacked the new counters, so the exact cause of every historical failure remains unresolved.

## Reproduce and study

```powershell
.\mvnw.cmd -B -ntp -Predis-it clean verify
.\demo\audit.ps1 -RunId localreview
python benchmarks/run.py .local/review-diagnostics --repeats 1 --vus 10 50 100
python deploy/verify_local.py .local/review-production --project gateflow-prod-test-review
```

Install Chromium using the [test setup](../deployment.md). The production rehearsal needs OpenSSL. Use a new run ID and follow the [Docker context workaround](../testing.md) if testing from a synced checkout.

- [30-chapter learning guide](../learning/README.md) and [source walkthrough](../learning/SOURCE_CODE_WALKTHROUGH.md)
- [50 interview questions](../interview.md), split into 15 fundamental, 20 intermediate and 15 advanced, with six additional Kubernetes and cloud follow-ups
- [Timed project explanations and three resume bullets](../resume.md) and the [recorded demo](../demo.md)
- [DigitalOcean and Azure VM preparation](../cloud-deployment.md#provider-specific-setup)

## Remaining gates

Production Actions deployment and the public demo require explicit deployment approval after student eligibility, credit and billing verification. They also require VM and DNS setup, a trusted certificate, provider firewall checks and a live smoke run. The hosted Actions rehearsal and local production run only exercise disposable fixtures. One-host tests leave production capacity, external packet filtering and cross-host recovery unmeasured.

## Local commits

- `4181f67` records load diagnosis instrumentation, raw measurements and the cap comparison.
- `5a1a4a8` fixes dashboard session isolation, cacheable demo content and secret exclusions.
- `28910ae` patches the production images and checks all application image tags after rollback.
- Run `git log -1 -- docs/handoff/DAY_2.md` for the report commit.
