# Performance benchmarking

## From first principles

**Problem.** Throughput alone can hide failures and unrealistic load modeling.

**Why GateFlow needs it.** GateFlow needs comparable local measurements with honest limits.

**Mechanism.** Warm the process, measure a steady interval, repeat, and relate throughput to success rate and tail latency.

**Analogy.** Compare checkout lanes while tracking both paid orders and abandoned carts.

**Small example.** Fast HTTP 503 responses can inflate completion RPS without increasing useful capacity.

## In GateFlow

The k6 runner records named topology and policy trials with raw summaries and Docker resource samples.

Read [`benchmarks/run.js`](../../benchmarks/run.js), [`benchmarks/run.py`](../../benchmarks/run.py).

### Read the code line by line

1. [run.js:24](../../benchmarks/run.js#L24) — ``warmup: { executor: 'constant-vus', vus: clients, duration: `${warm}s`, gracefulStop: '0s' },``. Warm the workload before observing metrics.
2. [run.js:34](../../benchmarks/run.js#L34) — ``if (exec.scenario.name !== 'steady') return;``. Exclude warm-up from custom counts.
3. [run.js:38](../../benchmarks/run.js#L38) — ``limited.add(Number(response.status === 429));``. Separate expected quota rejection from other errors.
4. [run.js:40](../../benchmarks/run.js#L40) — ``latency.add(response.timings.duration);``. Measure steady request latency.
5. [run.py:107](../../benchmarks/run.py#L107) — ``resources = observer.submit(sample_resources, warm + steady / 2) if steady >= 30 else None``. Collect a Docker CPU and memory observation.
6. [run.py:117](../../benchmarks/run.py#L117) — ``after = {gateway: gateway_counters(compose, gateway) for gateway in gateways}``. Compare with the pre-run counters to identify admissions, route outcomes and upstream attempts across the warm-up and measured periods.

## Engineering implications

- **Data structures and algorithms.** k6 counters/trends, fixed VUs, repeated run groups.
- **Time and space.** Runtime scales with the number of trials and duration.
- **Concurrency.** Concurrent VUs share application capacity; topology cases run sequentially.
- **Failure behavior.** Fast rejection affects latency; classify outcomes before interpreting tail measurements.
- **Security.** Load only isolated synthetic services.
- **Alternative.** Constant arrival rate and isolated load-generator host.
- **Tradeoff.** Constant VUs are reproducible while completed throughput responds to service latency.

## Practice and interview

Compute successful and total RPS for one raw row. Compare steady k6 HTTP 503 with the gateway's admission series. Explain why a gateway counter spanning warm-up and steady traffic can exceed the k6 steady count.

**Question.** Why report average and p99 together?

**Answer.** The average describes central cost while p99 makes slower tail behavior visible.
