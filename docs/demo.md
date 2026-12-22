# Local GateFlow walkthrough

Start with `python demo/manage.py up`. Open [Administration](http://127.0.0.1:3001), use the local administrator credential, and keep the secret file out of the recording. [Grafana](http://127.0.0.1:3000/d/gateflow) shows the same replicas from the metrics side.

[Final 66-second Playwright walkthrough](evidence/media/audit-demo.webm), [dashboard screenshot](evidence/media/audit-dashboard.png), and [upstream screenshot](evidence/media/audit-upstreams.png). The earlier [Day 2 recording](evidence/media/gateflow-demo.webm) remains available. The audit recording uses a temporary route and verifies each traffic change against both gateways.

## 60–90 second demonstration

| Time | Show | Explain |
| --- | --- | --- |
| 0–12 s | Route list and replica count | Two gateways use the same Redis quotas and versioned PostgreSQL route source. |
| 12–30 s | Create a public route | A validated proposal becomes one PostgreSQL revision. |
| 30–46 s | Edit the path and quota, then disable and re-enable the route | The edit updates both replicas without restart. A disabled route stays in PostgreSQL and stops matching. |
| 46–63 s | Open the Upstreams view | Prometheus shows scrape status and each replica’s local circuit state. |
| 63–78 s | Delete the demo route | The expected revision prevents concurrent edits from silently overwriting one another. |

For a fault demonstration, run `python demo/manage.py smoke --faults` and point to the shared 429 distribution, timeout and Redis readiness output. A five-minute walkthrough can also cover the token-bucket script, one-alternate retry budget, PostgreSQL compare-and-swap, and the tradeoff of keeping the last known configuration during a database outage.

## Five-minute technical demonstration

Use an isolated demo instance for outage steps. Never open credential files in the recording. The audit helper runs the same scenario family in a temporary Compose namespace.

1. **0–1 min.** Show both ports and readiness. Authenticate an orders request using the local key, then let the smoke suite exercise a generated JWT. Explain why catalog is public.
2. **1–2 min.** Show the captured two-port burst and the real 429 count. Create a temporary route in the dashboard, compare round robin and least connections, and explain how the live reconfiguration test verifies both active revisions.
3. **2–3 min.** Review the one-peer then all-peers-down checks and Redis/PostgreSQL recovery. Point out the difference between a direct probe and breaker state.
4. **3–4 min.** Open the Upstreams view and Grafana while inspecting Prometheus’s two targets. Describe why health, errors and latency are different signals.
5. **4–5 min.** Open [the benchmark report](benchmark-results.md). Use a row with errors to explain successful RPS and why this demo does not establish production capacity.
