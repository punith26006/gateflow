# Continuing GateFlow

## Local setup

1. Start Docker Desktop and run `python demo/manage.py up`.
2. Run `python demo/manage.py smoke --faults` and `python demo/control_test.py`.
3. Open the React dashboard at [127.0.0.1:3001](http://127.0.0.1:3001) and Grafana at [127.0.0.1:3000/d/gateflow](http://127.0.0.1:3000/d/gateflow).
4. Run `python demo/manage.py down` when finished. Preserve the PostgreSQL volume if you want to keep edited routes.

## Find the implementation

- Start with `GatewayHandler`, `RouteTable`, and `ProxyClient` for the request path.
- Read the two Lua scripts alongside the smoke fixtures to understand burst, refill and time-window boundaries.
- Read `RouteControl` and `RouteStore` for persistent activation and compare-and-swap.
- Read `dashboard/src/main.tsx` and `dashboard/src/api.ts` for forms, revision conflicts and operational data.
- Use [STATUS.md](../STATUS.md) and the [handoff](handoff/DAY_2.md) to distinguish measured behavior from design limits.

## Self-study exercises

1. Draw the data and control paths from memory and identify which requests access PostgreSQL.
2. Set a new public route to a two-token sliding window, then verify the exact boundary under two replicas.
3. Send two route edits with the same ETag and explain the 412 result.
4. Change an upstream fixture to return 503, then observe the breaker in Grafana and explain capped failover.
5. Inspect a benchmark trial's raw JSON. Calculate the achieved success throughput and explain how rejected requests affect the combined latency percentiles.

**Glossary**. R2DBC is reactive database connectivity. ETag is the HTTP representation validator used for route revisions. A circuit breaker controls calls to a failing endpoint. A snapshot is the immutable route table held by one gateway. Quota fail-closed behavior rejects requests when the shared budget cannot be checked.
