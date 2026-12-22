# GateFlow

GateFlow is a Java 21 reverse proxy for controlled HTTP APIs. Its two WebFlux replicas authenticate requests, share quotas in Redis, and balance traffic across two upstreams. PostgreSQL stores versioned route configuration. The React console edits routes and shows operational data. See the [41-item checklist](STATUS.md) for verification status.

## Local demo

Install Docker with Compose v2 or newer and Python 3.10 or newer. The Docker build uses Java 21. Start the Docker backend and run these commands from the repository root.

```powershell
python demo/manage.py up
python demo/manage.py smoke --faults
python demo/control_test.py
```

The first command builds the Java and dashboard images, generates per-workspace demo credentials, and waits for Compose services. The second verifies request handling, the shared quota, observability and failure recovery. The third verifies PostgreSQL writes, propagation and recovery and temporarily recreates the PostgreSQL container with its existing volume. Use `python demo/manage.py down` to stop the demo. The named PostgreSQL volume retains routes after shutdown.

| Listener | Gateway A | Gateway B |
| --- | --- | --- |
| API | `127.0.0.1:8080` | `127.0.0.1:8081` |
| Health and metrics | `127.0.0.1:9091` | `127.0.0.1:9092` |

| Local service | Listener |
| --- | --- |
| React administration | [127.0.0.1:3001](http://127.0.0.1:3001) |
| Prometheus | [127.0.0.1:9090](http://127.0.0.1:9090) |
| Grafana dashboard | [GateFlow Operations](http://127.0.0.1:3000/d/gateflow) |

PostgreSQL, Redis and the upstreams have no host ports in the demo. If a host port is in use, set the corresponding override from [.env.example](.env.example) in the same shell for both `up` and `smoke`.

The demo gives PostgreSQL a stable address on a dedicated internal network so a database container recreation preserves the address cached by warm replicas. If the default subnet overlaps another Docker network, set both `GATEFLOW_DB_SUBNET` and `GATEFLOW_DB_ADDRESS` to an available subnet and an address within it.

```powershell
Invoke-RestMethod 'http://127.0.0.1:8080/api/catalog?item=42'
Invoke-RestMethod 'http://127.0.0.1:9091/actuator/health/readiness'
$demo = Get-Content -Raw .local/demo-credentials.json | ConvertFrom-Json
Invoke-RestMethod 'http://127.0.0.1:8081/api/orders' -Headers @{'X-API-Key' = $demo.api_key}
```

## Request behavior

| Route prefix | Methods | Authentication | Token bucket |
| --- | --- | --- | --- |
| `/api/orders` | GET, HEAD, POST, PUT, PATCH, DELETE | X-API-Key or HS256 Bearer JWT | 12 tokens, 1 token/second, per verified identity |
| `/api/catalog` | GET, HEAD | Public | 100 tokens, 25 tokens/second, shared by anonymous callers |

Route prefixes match on a slash boundary, with the longest match winning. GateFlow preserves the method, path, raw query, bounded body, and end-to-end response status and headers. It removes connection-specific headers, proxy credentials, cookies, and client-supplied trusted identity. Requests with valid credentials carry a rebuilt `X-GateFlow-Identity` to the selected upstream.

| Gateway status | Meaning |
| --- | --- |
| 400 | Invalid or ambiguous path |
| 401 | Missing, invalid, or ambiguous credentials |
| 404 | No matching route |
| 405 | Method disabled for this route |
| 413 | Request is larger than the configured cap |
| 429 | Bucket is empty, with a `Retry-After` header in seconds |
| 502 | Upstream transport or response failure |
| 503 | Redis unavailable, all upstream circuits unavailable, or admission limit reached |
| 504 | Upstream or gateway deadline expired |

Upstream HTTP responses can also carry these statuses. Locally generated route errors include a JSON `error` code. Admission rejection and transport-level errors can be bodyless.

## Developer checks

Use Java 21 and the Maven Wrapper for local builds. The optional integration profile starts its own Redis container using Testcontainers.

```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp -Predis-it verify
docker compose --env-file .local/demo.env config --quiet
```

On Linux or macOS, use `./mvnw`. The default CI workflow runs the first Maven command. The manually triggered Compose job adds the Redis integration profile and the fault smoke test.

## Route administration

Open the React console and use the `admin_token` from the ignored `.local/demo-credentials.json` file. The console keeps the credential in memory for its current session. Use **New route** to select a path, methods, access mode, upstreams and quota. Enable or disable an existing route without deleting it. **Upstreams** shows scraped replica and circuit state.

The management API uses an administrator Bearer token distinct from data-plane credentials. `GET /control/routes` returns the current record and revision ETag. `POST /control/routes`, `PUT /control/routes/{id}`, and `DELETE /control/routes/{id}` require that ETag in `If-Match`. A stale write receives 412. `GET /control/state` reports the contacted replica’s active revision and source health. A healthy peer normally polls every 500 ms. A database outage stops writes while running replicas keep their last validated snapshots.

```powershell
$demo = Get-Content -Raw .local/demo-credentials.json | ConvertFrom-Json
$adminHeaders = @{ Authorization = "Bearer $($demo.admin_token)" }
Invoke-RestMethod 'http://127.0.0.1:8080/control/routes' -Headers $adminHeaders
Invoke-RestMethod 'http://127.0.0.1:8081/control/state' -Headers $adminHeaders
```

## Benchmarks and walkthrough

See the [final k6 results](docs/benchmark-results.md), [recorded demo](docs/demo.md), [Day 2 handoff](docs/handoff/DAY_2.md), and [release audit](docs/evidence/FINAL.md).

For maintenance and interview practice, start with the [30-chapter learning guide](docs/learning/README.md), [seven-day study plan](docs/learning/STUDY_PLAN.md), and [50 interview questions](docs/interview.md). The [API reference](docs/api-reference.md), [deployment instructions](docs/deployment.md), and [troubleshooting guide](docs/troubleshooting.md) cover supported local workflows.

The [Linux VM deployment profile](docs/cloud-deployment.md) adds a public read-only demo, TLS termination, private administration and a rollback rehearsal. The deployment readiness checklist in [STATUS.md](STATUS.md#deployment-deliverables) tracks the live URL and provider verification.

The [Kubernetes runbook](docs/kubernetes.md) covers kind, Helm, Redis across replicas, HPA, monitoring, rolling updates and DigitalOcean Terraform validation. The [Kubernetes evidence](docs/evidence/KUBERNETES.md) includes measured local results and their limits.

## Configuration and limits

[application.yml](src/main/resources/application.yml) supplies the startup seeds and static upstream allowlist. Compose activates the `control` profile. The PostgreSQL record is authoritative after initialization. The standalone profile can use a fixed YAML snapshot. Protected routes require configuration for every credential type they accept. Keep the generated credentials under Git-ignored `.local/` and use the same namespace, policies, and credentials on replicas that share Redis.

GateFlow buffers bounded HTTP/1.1 payloads and keeps breaker state, least-connections counts, and optional response cache entries locally. The demo runs plaintext HTTP on localhost and uses one PostgreSQL primary and one ephemeral Redis primary. The dashboard shows both direct HTTP reachability probes and traffic-driven circuits. A production-facing deployment needs TLS and stricter network and database isolation. WebSocket, CONNECT, streaming responses and browser-session proxying are outside the supported contract.

See [architecture and decisions](docs/architecture.md), [Day 1 test evidence](docs/evidence/2026-12-22.md), and the [Day 1 handoff](docs/handoff/DAY_1.md).

## License

GateFlow’s original code and documentation are licensed under the [MIT License](LICENSE).

### Third-party notices

The included Apache Maven Wrapper 3.3.4 launcher scripts retain their [Apache 2.0 license](third-party/maven-wrapper/LICENSE) and [upstream notice](third-party/maven-wrapper/NOTICE). Maven, npm, and the container registries supply the separately licensed dependencies and images at build or startup time.
