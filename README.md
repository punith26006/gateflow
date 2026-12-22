# GateFlow

GateFlow is a Java 21 reverse proxy for controlled HTTP APIs. Two independent WebFlux gateway instances authenticate requests, share quotas in Redis, and balance traffic across two upstreams. See [STATUS.md](STATUS.md) for the current verification state.

## Local demo

Install Docker with Compose v2 or newer and Python 3.10 or newer. The Docker build uses Java 21. Start the Docker backend and run these commands from the repository root.

```powershell
python demo/manage.py up
python demo/manage.py smoke --faults
```

The first command builds and tests the gateway image, generates per-workspace demo credentials, and waits for all five services to become healthy. The second checks both replicas, runs a concurrent quota burst, and temporarily stops the demo upstreams and Redis to test recovery. It restores the affected containers. Use `python demo/manage.py down` to remove the demo containers and networks.

| Listener | Gateway A | Gateway B |
| --- | --- | --- |
| API | `127.0.0.1:8080` | `127.0.0.1:8081` |
| Health and metrics | `127.0.0.1:9091` | `127.0.0.1:9092` |

The demo starts Redis and both upstreams on a private network without host ports. If a host port is in use, set the corresponding override from [.env.example](.env.example) in the same shell for both `up` and `smoke`.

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

## Configuration and limits

[application.yml](src/main/resources/application.yml) is the startup configuration. Use external Spring Boot configuration for separate environments. Each protected route requires configuration for every credential type it accepts. The bundled demo generates a local API key and signing key under Git-ignored `.local/`. Set a distinct quota namespace for an independent deployment and use the same route IDs, quota settings, and credentials on replicas that share Redis.

GateFlow buffers bounded HTTP/1.1 payloads and keeps breaker state locally. The demo runs plaintext HTTP on localhost, uses a single ephemeral Redis primary, and has no active upstream health probes. For production-facing traffic, use TLS termination and enforce network access to Redis, upstreams, and Actuator. WebSocket, CONNECT, streaming responses, dynamic configuration reloads, and browser-session proxying are outside the Day 1 contract.

See [architecture and decisions](docs/architecture.md), [Day 1 test evidence](docs/evidence/2026-12-22.md), and the [Day 1 handoff](docs/handoff/DAY_1.md).
