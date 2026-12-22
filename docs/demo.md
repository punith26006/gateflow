# Local GateFlow walkthrough

Start with `python demo/manage.py up`. Open [Administration](http://127.0.0.1:3001), use the local administrator credential, and keep the secret file out of the recording. [Grafana](http://127.0.0.1:3000/d/gateflow) shows the same replicas from the metrics side.

[Recorded Playwright walkthrough](evidence/media/gateflow-demo.webm) and [dashboard screenshot](evidence/media/gateflow-dashboard.png). The 67-second recording uses a temporary route and verifies each traffic change against both gateways.

## 60–90 second demonstration

| Time | Show | Explain |
| --- | --- | --- |
| 0–12 s | Route list and replica count | Two gateways use the same Redis quotas and versioned PostgreSQL route source. |
| 12–30 s | Create a public route | A validated proposal becomes one PostgreSQL revision. |
| 30–46 s | Edit the path and quota, then disable and re-enable the route | The edit updates both replicas without restart. A disabled route stays in PostgreSQL and stops matching. |
| 46–63 s | Open the Upstreams view | Prometheus shows scrape status and each replica’s local circuit state. |
| 63–78 s | Delete the demo route | The expected revision prevents concurrent edits from silently overwriting one another. |

For a fault demonstration, run `python demo/manage.py smoke --faults` and point to the shared 429 distribution, timeout and Redis readiness output. A five-minute walkthrough can also cover the token-bucket script, one-alternate retry budget, PostgreSQL compare-and-swap, and the tradeoff of keeping the last known configuration during a database outage.
