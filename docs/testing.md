# Testing GateFlow

| Layer | Runner | Representative coverage |
| --- | --- | --- |
| JVM | Maven Surefire | YAML, route path, credentials and claims, admission and cancellation, headers, deterministic cache rules, balancing, breakers and deadlines |
| Real Redis | Maven Failsafe and Testcontainers | Atomic split quota, expiry and identity separation against a Redis process |
| Live services | `demo/manage.py smoke --faults` | Two proxies, Redis/Lua, safe failover, all-upstream failure, Redis outage, metrics and Grafana |
| Control plane | `demo/control_test.py` | Persistent PostgreSQL, validation, conditional revision race, cold/warm recovery, sliding window and cache TTL |
| Distributed scenarios | `demo/audit_test.py` | Both one-upstream failures, active probe transitions, gateway A stop/start and live route edit under split traffic |
| Browser | Playwright | Login, route lifecycle, controls and displayed backend circuit data |
| Performance | k6 in Compose | Direct vs single and dual, plus algorithm and cache comparisons |

```powershell
.\mvnw.cmd -B -ntp -Predis-it clean verify
python -m compileall -q demo benchmarks
Push-Location dashboard
npm.cmd ci
npm.cmd run build
Pop-Location
.\demo\audit.ps1 -RunId localverify
```

The audit helper uses a dedicated Compose name, port set, network and volume. It stops only its own containers and leaves its volume. Use a fresh run ID each time. Install a project-local Chromium first via [deployment](deployment.md). Actual counts and output excerpts are in the [final evidence](evidence/FINAL.md).

If Docker reports `invalid file request Dockerfile` from a OneDrive checkout, export the reviewed source to a new temporary directory outside the synced tree. Run the audit from that directory with its own generated fixtures and an installed Playwright Chromium. The December 23 audit used this path successfully.
