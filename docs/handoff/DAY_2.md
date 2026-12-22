# GateFlow Day 2 handoff

The expanded stack is implemented in the local repository. [STATUS.md](../../STATUS.md) tracks all 41 deliverables individually. The hosted GitHub verification and publication steps remain subject to repository approval.

## What runs locally

- Java 21 reactive reverse proxy with checked origins, API keys and JWTs, atomic Redis quotas, deadlines, circuit breakers and safe failover.
- PostgreSQL and Spring Data R2DBC route management with conditional writes and versioned polling. Already-running gateways keep their last valid snapshot through a database outage.
- React, TypeScript and Tailwind console for authenticated CRUD, toggles and operational metrics. Prometheus scrapes both replicas and Grafana presents operational panels.
- Optional exact sliding windows, local least-connections balancing and bounded public response caching. These policies are selected per route in the console.

## Verify and reproduce

```powershell
python demo/manage.py up
python demo/manage.py smoke --faults
python demo/control_test.py
.\mvnw.cmd -B -ntp -Predis-it clean verify
python benchmarks/run.py .local/another-benchmark-run
```

The standard suite passed 43 tests and the Redis profile passed two integration tests. The browser scenario verified create, edit, disable, enable and delete and used both gateway listeners to check activation. See the [Day 2 evidence](../evidence/DAY_2.md) and [benchmark report](../../benchmarks/README.md) for outcomes and raw data. The [recorded walkthrough](../demo.md), [interview notes](../interview.md), [resume draft](../resume.md) and [continuation guide](../FOR_AFTER_DEC30.md) are ready locally.

## Operational limits

Route revision convergence is eventual, and replicas are independently consistent at each published revision. This controlled localhost demo has a single database and Redis primary. Redis quota state is ephemeral, while PostgreSQL routes persist in the named volume. The benchmark covers the P0 data-plane image with the control plane and caching outside its request path. Benchmark errors reflect the local fixture and host workload as well as the gateway behavior.

## Local work

- `f07139a` — Provision Prometheus, Grafana and the k6 matrix.
- `e173757` — Add persistent live routes and administration console.
- See the local Git log for the final evidence and benchmark collector commit.

## Final audit follow-through

The independent audit hardened cache keys and metadata handling, added observable admission rejections and direct upstream probes, isolated the fault-suite data, and remediated a transitive SCRAM advisory. Use [the release gate](../evidence/FINAL.md) for the latest counts instead of the historical runs in this handoff. It links the 41-item audit, six-case k6 comparison, fault evidence and explicit release limits.

Start with the [two-hour walkthrough and study plan](../learning/STUDY_PLAN.md) for interview preparation. Local commits and a reproducible demo are available. GitHub-hosted CI and publication need repository approval.

Audit implementation is in `6db9198` and the learning materials are in `bafc367`. The final comparison used 18 repeated 10-VU policy trials. The previous 50/100-VU trials remain separate. The final audited Compose run and follow-ups stopped their temporary containers while leaving the original demo running.
