# GateFlow

GateFlow is a distributed API gateway built with Java 21, Spring Boot WebFlux, and Reactor Netty. Gateway replicas share request quotas through Redis Lua. PostgreSQL stores versioned routes, and a React console lets operators update and inspect them.

[Run locally](#run-locally) · [Verified results](#verified-results) · [API reference](docs/api-reference.md) · [Deployment paths](#deployment-paths) · [Feature status](STATUS.md)

## Architecture

```mermaid
flowchart LR
    Client[API clients] --> Gateway[WebFlux gateway replicas]
    Gateway --> Redis[(Redis shared quotas)]
    Gateway --> Upstream[Allowlisted upstreams]
    Admin[React administration] --> Control[Authenticated control API]
    Control --> Database[(PostgreSQL route revisions)]
    Database --> Gateway
    Gateway --> Metrics[Prometheus]
    Metrics --> Grafana[Grafana]
```

- **Request path.** GateFlow matches the longest configured route prefix, verifies API keys or JWTs, and applies a shared token bucket or sliding window. It forwards bounded HTTP/1.1 requests to configured upstreams using round robin or least connections. Circuit breakers, timeouts, and one alternate attempt for eligible bodyless GET or HEAD requests limit failures. Routes can opt into caching for eligible public responses.
- **Control plane.** The management API validates route changes and uses a PostgreSQL revision to reject stale writes. Gateway replicas poll for committed changes and switch to a validated snapshot without restarting. During a database outage, a running replica can keep using its last validated snapshot.
- **Observability.** Prometheus collects request latency, outcomes, and circuit state. Grafana and the admin console show operational data. The demo keeps direct health probes distinct from traffic-driven circuit state.

See the [architecture diagrams and design decisions](docs/architecture.md) and [database design](docs/database-design.md).

## Run locally

Install Docker with Compose v2 or newer and Python 3.10 or newer. From the repository root, start the services and query the public catalog.

```powershell
python demo/manage.py up
Invoke-RestMethod 'http://127.0.0.1:8080/api/catalog?item=42'
```

The startup command builds the images, generates local credentials in Git-ignored `.local/`, and waits for Compose services. Use `python demo/manage.py down` to stop the stack. The named PostgreSQL volume retains route configuration.

| Component | Local address |
| --- | --- |
| Gateway replicas | [8080](http://127.0.0.1:8080/api/catalog) and [8081](http://127.0.0.1:8081/api/catalog) |
| Gateway readiness | [9091](http://127.0.0.1:9091/actuator/health/readiness) and [9092](http://127.0.0.1:9092/actuator/health/readiness) |
| Administration console | [3001](http://127.0.0.1:3001) |
| Prometheus | [9090](http://127.0.0.1:9090) |
| Grafana | [GateFlow Operations](http://127.0.0.1:3000/d/gateflow) |

### Try the protected route

| Route prefix | Methods | Access | Default quota |
| --- | --- | --- | --- |
| `/api/orders` | GET, HEAD, POST, PUT, PATCH, DELETE | API key or HS256 Bearer JWT | 12 tokens, refilling at 1 per second per verified identity |
| `/api/catalog` | GET, HEAD | Public | 100 tokens, refilling at 25 per second for the shared anonymous identity |

```powershell
$demo = Get-Content -Raw .local/demo-credentials.json | ConvertFrom-Json
Invoke-RestMethod 'http://127.0.0.1:8081/api/orders' -Headers @{'X-API-Key' = $demo.api_key}
```

Use `admin_token` from the same local file to sign in to the admin console. Create a route, edit its policy, toggle it, or inspect the upstream state. Management API writes require an `If-Match` revision ETag. A stale write returns HTTP 412. See the [API reference](docs/api-reference.md) for request formats and error responses.

![GateFlow local administration console showing route configuration, gateway replica count, and request metrics](docs/evidence/media/audit-dashboard.png)

## Verified results

| Check | Observed result |
| --- | --- |
| Shared Redis quota on kind | At both two and four replicas, a 24-request burst admitted 12 requests and returned 12 HTTP 429s with `Retry-After`. |
| Horizontal scaling on kind | HPA scaled from two to four Ready gateway pods under k6 load and later returned to two. |
| Controlled rolling update on kind | At about 15 requests/s, all 2,326 issued requests returned HTTP 200, with no dropped iterations and **22.93 ms p95**. The rollout completed inside the measurement window. |
| Overloaded rolling update on kind | The separate 40-VU trial returned 62,492 HTTP 429s and recorded 185 unexpected failures across 65,621 attempts. |
| Failure tests | Local tests covered pod replacement, upstream failover, Redis outage and recovery, and Helm rollback. The Calico lab verified allowed and denied paths. |

These results describe specific local workloads. See the [Kubernetes evidence and raw results](docs/evidence/KUBERNETES.md), [Compose benchmarks](docs/benchmark-results.md), and [recorded demo](docs/demo.md).

On December 23, both hosted CI jobs passed on published commit `11559e7`. The production Compose preflight also passed with VM deployment disabled. Kubernetes runtime and rollout measurements came from local kind runs. [Full CI](https://github.com/punith26006/gateflow/actions/runs/51229885544) · [Production preflight](https://github.com/punith26006/gateflow/actions/runs/51230983675) · [Kubernetes preflight](https://github.com/punith26006/gateflow/actions/runs/51092411105)

## Developer checks

```powershell
.\mvnw.cmd -B -ntp clean verify
.\mvnw.cmd -B -ntp -Predis-it verify
```

Use `./mvnw` on Linux or macOS. The `redis-it` profile starts its own Redis instance through Testcontainers. The Day 2 local audit passed 44 JVM tests, two real Redis tests and three Chromium browser tests. See the [test guide](docs/testing.md) and [failure scenarios](docs/failure-scenarios.md). Use the [isolated audit procedure](docs/deployment.md#separate-audit-deployment) for tests that stop services.

## Deployment paths

| Path | Scope |
| --- | --- |
| [Local Docker Compose](docs/deployment.md) | Full demo with two gateways, the PostgreSQL control plane, the React console, and private data services. |
| [Kubernetes with Helm](docs/kubernetes.md) | kind-tested data plane with development, staging, and production values, HPA, probes, disruption budget, and network policies. |
| [Linux VM profile](docs/cloud-deployment.md) | Locally rehearsed production Compose with Nginx, HTTPS, a public read-only view, private administration, and rollback. |
| [DigitalOcean Terraform](infra/terraform/digitalocean) | Validated infrastructure configuration. Managed deployment and a public demo URL are pending. |

GateFlow targets controlled HTTP APIs and buffers bounded HTTP/1.1 requests. The local profiles use a single Redis instance. The Compose control plane uses a single PostgreSQL primary. See [known limits](docs/limitations.md) and the [defensive security review](docs/security.md) for operational boundaries.

## Learn the project

- [Source walkthrough](docs/learning/SOURCE_CODE_WALKTHROUGH.md) and [30-chapter learning guide](docs/learning/README.md)
- [Interview questions and answers](docs/interview.md) and [resume brief](docs/resume.md)
- [Delivery and deployment checklists](STATUS.md)

## License

GateFlow's original code and documentation use the [MIT License](LICENSE). The bundled Apache Maven Wrapper 3.3.4 scripts retain their [Apache 2.0 license](third-party/maven-wrapper/LICENSE) and [upstream notice](third-party/maven-wrapper/NOTICE).
