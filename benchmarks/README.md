# GateFlow benchmark

With Docker running and `gateflow-local:0.1.0` built by `python demo/manage.py up`, run this from the repository root.

```powershell
python benchmarks/run.py .local/benchmark-check --quick
python benchmarks/run.py .local/benchmark-run
python benchmarks/run.py .local/policy-run --policies --vus 10
python benchmarks/run.py .local/diagnostic-run --repeats 1 --vus 10 50 100
```

Use a new output directory for each invocation. The runner creates a private benchmark project, uses a separate high-capacity quota configuration and removes only its own containers and networks afterward. The three topologies are one direct Python upstream, one gateway distributing to two upstreams, and requests split over two gateways and two upstreams. Both gateway topologies use one Redis primary. All send `GET /bench?fixture=1`. Authentication and caching are disabled for this isolated route.

The full matrix uses 10, 50, and 100 constant VUs, 10 seconds of warm-up, 30 measured seconds, and three runs per topology and load level. The runner records k6 summaries, admission and failure counts, p50/p95/p99, a Docker CPU and memory sample when available, and a CSV. Quick mode checks compatibility at one load level. Use `success_rps` and `success_p95_ms` alongside error counts when a topology sheds load. The direct baseline has one upstream, so differences include topology and fixture effects as well as gateway overhead.

New trials report HTTP 502, 503 and 504 and transport failures separately in the steady CSV. Each proxied trial also saves a `.gateway.json` file with deltas for gateway route and attempt counters and Redis script calls and server-side execution time. Those snapshots bracket warm-up and steady traffic together. Use the sampled Docker CPU, memory and PIDs alongside these deltas. Set `GATEFLOW_BENCH_MAX_IN_FLIGHT` to vary the benchmark-only admission and per-origin pool limits. The ordinary default is 64 per replica. Use a fresh result directory for the comparison.

The [final six-case policy audit](../docs/benchmark-results.md) adds sliding window, least connections, and cache-enabled cases, plus averages, cache hits and HTTP 503 counts.

## Results

All 27 trials completed on the local Docker Desktop host. The table reports the median of three trial success rates and successful-request p95s. Error counts aggregate the requests across those trials. See [every trial](raw/day2-p0/summary.csv), [image and environment metadata](raw/day2-p0/environment.json), and the accompanying k6 and Docker sample JSON in [raw/day2-p0](raw/day2-p0/).

| VUs | Topology | Median success RPS | Median success p95 (ms) | Errors across three trials |
| --- | --- | ---: | ---: | ---: |
| 10 | Direct | 188.7 | 60.0 | 0 / 16,997 |
| 10 | Single gateway | 348.0 | 59.8 | 0 / 27,504 |
| 10 | Two gateways | 610.4 | 57.3 | 0 / 50,713 |
| 50 | Direct | 885.0 | 60.3 | 2 / 78,782 |
| 50 | Single gateway | 1,397.6 | 72.9 | 5,248 / 121,318 (4.33%) |
| 50 | Two gateways | 2,253.0 | 58.6 | 4,061 / 206,653 (1.97%) |
| 100 | Direct | 1,581.0 | 71.0 | 32 / 140,360 (0.02%) |
| 100 | Single gateway | 1,608.2 | 96.4 | 551,361 / 694,303 (79.41%) |
| 100 | Two gateways | 1,897.9 | 117.8 | 10,958 / 168,547 (6.50%) |

Across the matrix there were 1,505,177 observations, 933,514 successful responses, 571,662 other errors, zero HTTP 429s and one unclassified sample. The single-gateway 100-VU runs generated many failed responses, so counting all responses as successful throughput would substantially overstate capacity. The benchmark route’s Redis quota is intentionally above the measured traffic. The shared-quota smoke test separately verifies 429s.

The runner measured the P0 image from commit `7ca96e8` with caching disabled and no PostgreSQL calls in the request path. Compose kept the benchmark containers separate from the development stack. Builds and tests shared the same host during the matrix. The direct fixture also showed request timeouts and EOFs under load.

One in-flight k6 iteration reached the steady boundary after incrementing the total but before recording its outcome. The collector preserves that observation in `unclassified`. The first runner stopped on the counter mismatch after saving trial 26. The final dual-gateway trial resumed with an image rebuilt from the same `7ca96e8` source archive, and its image ID is recorded separately. New runs tag their source image locally on startup to support resumes.

```powershell
python benchmarks/run.py .local/benchmark-run --resume
```
