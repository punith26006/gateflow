# Kubernetes engineering evidence

December 22, 2026 IST. The original 41-feature evidence and the [Compose deployment rehearsal](DEPLOYMENT_PREP.md) remain available. The independent baseline ran the Java and Redis suites again with 44 JVM tests and two real Redis cases passing. The isolated Compose smoke, control, distributed and browser runs completed. The two Chromium cases passed again.

The baseline review followed authorization and header filtering through `RequestAuthentication` and the proxy, shared server-time decisions in both Lua scripts, immutable route publication, Caffeine cache keys and active revisions, and cancellation and bounded attempts in `ProxyClient`. Existing regression suites cover those paths. The Kubernetes work keeps the same gateway application and preserves its earlier benchmark evidence.

Helm 3.22.2 linted the development, staging, and production profiles. The Kubernetes API accepted 23 development, 23 staging, and 15 production objects in server dry-run. Production validation used non-live fixture endpoints. Terraform 1.14.3 initialized the signed DigitalOcean 2.113.0 provider with its backend disabled and returned successful format and validation results. No cloud account credentials, plan or apply were used.

kind 0.33.0 started Kubernetes v1.36.4 after a cgroup v1-compatible kubelet configuration was supplied. The earlier bootstrap failed before the API server came up. Helm deployed the gateway, Redis and both upstreams. Metrics Server returned CPU and memory from `kubectl top pods`. The PDB allowed one voluntary disruption. The initial kindnet policy controller logged nftables netlink errors while the allowed client's test requests timed out. A separate Calico v3.33.1 kind cluster with its legacy iptables backend accepted requests to both gateway pods and the Service from an approved pod. It denied the metrics listener from that pod and denied the data Service from an unapproved pod. A stressed two-pod burst on that cluster also returned three HTTP 503 responses, so quota evidence below uses the separate functional run.

Trivy 0.77.0 scanned the local Java production image with the advisory data cached after the first download timed out. The result was 81 medium and 24 low Ubuntu package findings, zero reported Java findings, and zero high or critical findings in that scan. The frontend npm audit reported zero vulnerabilities. These are advisory results for the scanned artifacts and database snapshots.

The hosted Kubernetes push run on `be7b31a` passed Helm and Terraform validation, the production runtime image build and the Trivy high/critical scan. GitHub recorded the manual-only kind step as skipped. The runtime results below come from the local kind lab. [Hosted Kubernetes preflight](https://github.com/punith26006/gateflow/actions/runs/51092411105)

## Functional and monitoring results

Four Ready gateway pods admitted 12 of 24 requests and returned 12 quota rejections in 0.356 seconds. Each rejection included `Retry-After`. A valid key reached the application and an invalid key returned 401. The failover probe continued to receive 200 from upstream B after upstream A stopped. Gateway service remained reachable after a pod deletion. Both gateway readiness and data recovered after a Redis outage during which the direct requests returned 503. Script elapsed times from the start of each fault were 42.876 seconds for the upstream restart, 4.581 seconds for the post-deletion service and readiness checks, and 24.576 seconds for Redis recovery. The pod duration measures the test’s readiness floor. [Functional JSON](../../benchmarks/raw/kubernetes/four-pod-functional.json)

A separate Calico test terminated one of two pods, returned HTTP 200 through the Service, and observed a new Ready pod UID in 30.116 seconds. Helm successfully upgraded the same release and rolled back to revision 1, recording the rollback as revision 3. The policy check passed before the upgrade and after the rollback. [Pod replacement](../../benchmarks/raw/kubernetes/calico-pod-replacement.json) · [Helm history](../../benchmarks/raw/kubernetes/calico-helm-history.json) · [Calico network check](../../benchmarks/raw/kubernetes/calico-network.json)

Prometheus DNS discovery scraped four gateway targets in the first lab. Inspecting real series identified the CPU total as `process_cpu_time_ns_total`. The chart now uses that series and rolls Grafana when its provisioned dashboard changes. The corrected Calico release verified two CPU series, five dashboard panels, and a datasource status of `OK`. [Initial monitoring](../../benchmarks/raw/kubernetes/monitoring.json) · [Corrected Calico monitoring](../../benchmarks/raw/kubernetes/calico-monitoring.json)

## In-cluster traffic

Requests originated from a k6 Job on the same Windows Docker Desktop VM as the gateway pods. Values report aggregate client-visible latency across outcomes. The catalog route shares a 25/s refill across all replicas, so attempted throughput can be far above successful throughput. No production-capacity or zero-downtime claim follows from this single-host experiment.

| Trial | Requests | Attempted RPS | Successful RPS | HTTP 429 | Unexpected | p95 | p99 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 40 VUs, 115 s, restart during overload | 65,621 | 570.72 | 25.60 | 62,492 | 185 | 209.70 ms | 458.62 ms |
| 15 scheduled requests/s, 95 s, rolling restart | 1,412 | 14.87 | 14.87 | 0 | 0 | 111.47 ms | 613.09 ms |
| 20 VUs, 100 s, HPA growth without restart | 59,062 | 590.34 | 25.03 | 56,535 | 23 | 98.55 ms | 162.51 ms |
| 15 scheduled requests/s, 155 s, full rolling restart | 2,326 | 15.01 | 15.01 | 0 | 0 | 22.93 ms | 39.71 ms |

The 95-second rollout had 13 dropped iterations at the load generator and did not capture all replacements completing before its traffic window ended. The 155-second trial recorded no dropped iterations, started the restart at 21.98 seconds, and first observed all updated pods Ready at 114.81 seconds, 92.83 seconds after the restart request. Sampled Ready pods ranged from two to four during that trial. The overloaded rollout and the HPA load missed the zero-unexpected-error threshold.

The HPA trial started with two Ready pods. Desired replicas reached four at 27.88 seconds, and four pods were Ready at 61.76 seconds. The controller subsequently reduced desired replicas to three at 192 seconds and two at 267 seconds from the traffic pod's start. A fresh burst immediately after load admitted 12 and throttled 12 across four pods in 0.886 seconds. After the lab was back at two Ready pods, the same bound held in 0.203 seconds. [Raw summaries and replica samples](../../benchmarks/raw/kubernetes/) · [HPA controller events](../../benchmarks/raw/kubernetes/hpa-rescale-events.json) · [Two-pod quota proof](../../benchmarks/raw/kubernetes/two-pod-quota.json)
