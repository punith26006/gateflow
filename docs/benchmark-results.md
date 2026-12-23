# Final benchmark results

The final audit ran 18 measured k6 trials, three repetitions each at 10 constant VUs for six cases. Each trial used 10 seconds of warm-up and 30 seconds of measured traffic. The runner recorded resource samples and raw k6 summaries. [Final CSV](../benchmarks/raw/final-audit/summary.csv) · [Image and environment](../benchmarks/raw/final-audit/environment.json) · [Raw trial directory](../benchmarks/raw/final-audit/)

## 10-VU comparison

Requests, errors and cache hits sum the three trials. RPS and latency columns are medians of the per-trial statistic, with RPS equal to successful RPS in these runs. Average and percentiles are in milliseconds. All cases recorded zero 429s and zero 503s. A separate quota test deliberately reaches the limit.

| Case | Requests | Errors | Cache hits | RPS | Average | p50 | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Direct upstream | 16,862 | 0 | 0 | 187.37 | 52.31 | 49.84 | 59.94 | 60.20 |
| Single gateway | 30,434 | 0 | 0 | 342.47 | 28.91 | 44.74 | 59.88 | 62.86 |
| Dual, token bucket and round robin | 55,453 | 0 | 0 | 627.27 | 15.64 | 3.33 | 57.21 | 61.96 |
| Dual, sliding window and round robin | 57,556 | 0 | 0 | 649.33 | 15.10 | 3.16 | 56.84 | 61.09 |
| Dual, token bucket and least connections | 34,377 | 0 | 0 | 382.63 | 25.87 | 5.34 | 57.06 | 59.75 |
| Dual, token bucket and cache enabled | 365,460 | 0 | 364,232 | 3,936.27 | 2.28 | 1.69 | 4.70 | 10.07 |

The fixture is a repeated cacheable public GET with a fixed query and one-second origin freshness. In the cached case 99.66% of observations hit a local cache and skipped the upstream hop while still consulting Redis. The hit rate and useful throughput are specific to that hot key. Scheduler and fixture effects varied between repetitions. The data does not isolate a CPU hot spot or justify treating the least-connections and sliding-window deltas as universal differences.

The machine was an Intel Core i5-12450H Windows 11 host. Docker reported Engine 29.9.1, 12 logical CPUs and 8,167,542,784 bytes assigned to the VM. The gateway image runs Java 21 with `-XX:ActiveProcessorCount=4 -XX:MaxRAMPercentage=55` and a 512 MiB Compose cap. The fixture uses the pinned Redis, Python, and k6 images in [benchmark Compose](../infra/compose.benchmark.yaml). The runtime image ID in metadata was built during the audit before the later dependency override and bounded DNS recovery change. The standalone benchmark does not use PostgreSQL or background probes. Development and initial audit work shared the host during the matrix. The `*.resources.json` files preserve sampled CPU and memory, not peak profiles.

## Higher prior loads

The earlier [27-run P0 matrix](../benchmarks/raw/day2-p0/summary.csv) provides separate 10/50/100 VU evidence. At 100 VUs it observed **79.41% errors** through one gateway and **6.50%** through two gateways in the local fixture. Those errors are consistent with overload and do not establish a safe workload above 10 VUs for all six policies. The final comparative runs therefore stayed at 10 VUs and did not tune admission based on attempted RPS alone.

## December 23 overload diagnosis

The fresh tests used the same Java 21 gateway image, synthetic GET fixture, high quota, 10 s warm-up and 30 s steady windows. The client ran in the same Docker VM with 12 logical CPUs and about 7.6 GiB RAM. Each case below is one trial. The 112-per-replica experiment changed the admission and per-origin pool settings together. The default cap for normal profiles is 64. [Default trial CSV and raw diagnostics](../benchmarks/raw/day2-diagnostics/admission-64/) · [Controlled 112-slot experiment](../benchmarks/raw/day2-diagnostics/admission-112/)

| In-flight cap | VUs | Topology | Successful RPS | Successful p95 (ms) | Errors / requests |
| ---: | ---: | --- | ---: | ---: | ---: |
| 64 | 10 | Direct | 192.13 | 59.84 | 0 / 5,764 |
| 64 | 10 | Single gateway | 349.63 | 59.87 | 0 / 10,489 |
| 64 | 10 | Two gateways | 643.87 | 56.90 | 0 / 19,316 |
| 64 | 50 | Direct | 891.17 | 60.37 | 0 / 26,735 |
| 64 | 50 | Single gateway | 1,383.27 | 65.51 | 4,728 / 46,227 |
| 64 | 50 | Two gateways | 2,621.73 | 45.20 | 0 / 78,652 |
| 64 | 100 | Direct | 1,614.47 | 70.30 | 7 / 48,441 |
| 64 | 100 | Single gateway | 1,747.53 | 79.11 | 307,338 / 359,764 (85.43%) |
| 64 | 100 | Two gateways | 2,951.77 | 73.25 | 4,111 / 92,665 (4.44%) |
| 112 | 100 | Direct | 1,632.33 | 70.07 | 1 / 48,971 |
| 112 | 100 | Single gateway | 1,962.47 | 94.66 | 0 / 58,874 |
| 112 | 100 | Two gateways | 2,296.57 | 103.13 | 0 / 68,897 |

**Where responses failed.** All twelve steady runs recorded zero HTTP 429s. The single gateway at 100 VUs and the default cap returned 307,338 steady HTTP 503 responses. Its counters spanning warm-up and steady reported 387,894 admission 503s and 13,907 route 503s, so at least 293,431 of the steady 503s came from admission shedding. This closed-loop client starts a new request immediately after a fast 503, which raised total completion RPS to 11,992.13 while only 1,747.53 RPS succeeded. At 50 VUs the same gateway reported no admission rejections. Its 4,707 steady HTTP 503s and 21 HTTP 504s coincided with upstream timeouts and open circuits. At 100 VUs across both replicas the default steady result contained 4,094 HTTP 503s and 17 HTTP 504s. Combined gateway counters recorded both admission rejections and circuit skips during that trial. Each direct 100-VU control had client transport failures. Two default-cap trials each retained one boundary observation classified as unknown.

**Capacity and tradeoffs.** The 112-slot single-gateway run raised successful RPS by 12.3% and cleared steady errors in that sample. Its successful p95 rose by about 15.5 ms. The two-gateway result cleared steady errors while successful RPS fell and p95 increased. Both 112-slot tests still recorded upstream timeouts in the interval that includes warm-up. This comparison supports backpressure as a major contributor and shows the cost of accepting more outstanding requests. Capacity guidance would require repeated trials with representative payloads and an upstream dependency profile.

**Resource and dependency observations.** The 100-VU gateway samples used roughly 275–297 MiB of their 512 MiB ceilings. Gateway CPU ranged from about 172% to 463% on active replicas, where 100% is one logical CPU. The JVM used `ActiveProcessorCount=4` and `MaxRAMPercentage=55`. The upstream sample reached 133 tasks against a 160 PID ceiling. Redis used roughly 8.3–8.5 MiB, with average server-side `EVALSHA` execution of 41–53 µs across the four proxied runs. The samples expose CPU demand and upstream contention. They do not isolate what triggered each upstream timeout, Redis network tail latency, or per-pool wait time. Connection-pool limits share the admission configuration, so the cap comparison cannot independently isolate pool tuning. The archived P0 runs did not record the new counters, so their exact error breakdown remains unknown.

The cache numbers above remain the result of the earlier repeated hot-key workload. The December 23 comparison was uncached.

```powershell
python benchmarks/run.py .local/new-policy-run --policies --vus 10
python benchmarks/run.py .local/new-diagnostics --repeats 1 --vus 10 50 100
$env:GATEFLOW_BENCH_MAX_IN_FLIGHT = '112'
try { python benchmarks/run.py .local/new-cap-diagnostics --repeats 1 --vus 100 }
finally { Remove-Item Env:GATEFLOW_BENCH_MAX_IN_FLIGHT }
```

To select a specific audited image, set `GATEFLOW_BENCH_IMAGE` in the same shell. For each new result directory, retain the metadata, k6 JSON, CSV and Docker samples together. [k6 summary options](https://grafana.com/docs/k6/latest/using-k6/k6-options/reference/)
