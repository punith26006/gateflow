# API reference

Gateway A listens on `127.0.0.1:8080` and B on `127.0.0.1:8081` in the default demo. Each has the same route contract. A path is eligible when its most specific configured prefix matches a full path segment. The demo seeds `/api/catalog` as public GET/HEAD and `/api/orders` as API-key or JWT authenticated. See [deployment](deployment.md) for startup and credentials.

| Interface | Request | Response |
| --- | --- | --- |
| Data plane | Configured path, method, raw query, bounded body and end-to-end headers | Upstream status, permitted headers and bounded body |
| Protected data plane | Exactly one `X-API-Key` or `Authorization: Bearer …` according to policy | Verified identity sent to the upstream, with request credentials removed |
| `GET /control/routes` | Administrator bearer token | Revision, route list and strong `ETag` |
| `POST /control/routes` | Administrator token, `If-Match`, JSON route | 201, committed route document and new ETag |
| `PUT /control/routes/{id}` | Same preconditions and complete replacement with matching ID | 200 and new route document. Change `enabled` to enable or disable it. |
| `DELETE /control/routes/{id}` | Administrator token and `If-Match` | 200 and new document without that ID |
| `GET /control/state` | Administrator token | Local `activeRevision`, last source check state and configured upstream names |
| `GET /control/metrics` | Administrator token | Prometheus-backed request, scrape, revision, breaker and probe samples |
| `GET /actuator/health/readiness` | Management listener on 9091 or 9092 | HTTP health status for the data plane |
| `GET /actuator/prometheus` | Management listener | Prometheus exposition with bounded route and upstream dimensions |

Example control document for a public route. Use a version read from the current ETag and an unused ID and path.

```json
{
  "id": "catalog-preview",
  "prefix": "/preview",
  "auth": "PUBLIC",
  "methods": ["GET", "HEAD"],
  "upstreams": ["upstream-a", "upstream-b"],
  "capacity": 100,
  "refillPerSecond": 10,
  "enabled": true,
  "balance": "ROUND_ROBIN",
  "cacheSeconds": 0,
  "algorithm": "TOKEN_BUCKET",
  "windowSeconds": 0
}
```

For `SLIDING_WINDOW`, set a positive `windowSeconds` and use zero `refillPerSecond`. Set `LEAST_CONNECTIONS` for local in-flight selection. A positive `cacheSeconds` requires public GET and still depends on eligible origin cache headers. A management route references upstream names from startup configuration.

Changing quota settings selects a different Redis key. During route propagation, replicas handling different quota settings can temporarily charge separate keys. Edits that preserve the quota settings and route ID continue using the same key.

```powershell
$demo = Get-Content -Raw .local/demo-credentials.json | ConvertFrom-Json
$headers = @{ Authorization = "Bearer $($demo.admin_token)" }
$current = Invoke-WebRequest 'http://127.0.0.1:8080/control/routes' -Headers $headers
$current.Headers.ETag
Invoke-RestMethod 'http://127.0.0.1:8081/control/state' -Headers $headers
```

Gateway-generated errors use an `error` code where the request reached its handler. Common statuses are 400 invalid input, 401 credentials, 404 unknown route, 405 disallowed method, 413 body limit, 415 non-JSON management write, 429 quota, 502 upstream transport/body failure, 503 admission or dependency failure, and 504 deadline. A 429 carries integral-second `Retry-After`. Control writes use 412 for a stale revision and 428 when the revision precondition is missing or invalid. A request rejected before the handler can have a smaller response.
