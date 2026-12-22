# Local deployment

The separate [Linux VM deployment profile](cloud-deployment.md) covers public HTTPS, private management, workflow preflight and rollback.

Use Windows PowerShell 7, Docker Desktop with Compose, Python 3 and Node 24. The Compose build uses the pinned Java 21 image. A host Maven check can use Java 21 or an installed LTS JDK that supports release 21. Docker uses free public images and brings up the infrastructure locally.

```powershell
python demo/manage.py up
docker compose --env-file .local/demo.env config --quiet
Invoke-RestMethod 'http://127.0.0.1:8080/api/catalog'
Invoke-RestMethod 'http://127.0.0.1:9091/actuator/health/readiness'
```

Access the console at [127.0.0.1:3001](http://127.0.0.1:3001), Prometheus at [127.0.0.1:9090](http://127.0.0.1:9090) and Grafana at [127.0.0.1:3000](http://127.0.0.1:3000). The other gateway listens on 8081 and its management port is 9092. The bootstrap command creates ignored credentials in `.local/`. To shut down containers while preserving PostgreSQL state, use `python demo/manage.py down`.

## Separate audit deployment

```powershell
Push-Location dashboard
$env:PLAYWRIGHT_BROWSERS_PATH = Join-Path (Split-Path $PWD) '.local/playwright'
npm.cmd ci
npm.cmd exec -- playwright install chromium --only-shell
Pop-Location
.\demo\audit.ps1 -RunId verify01
```

The audit ports are 18080/18081, 19091/19092, 19090, 13000 and 13001. The script writes logs under `.local/gateflow-audit-verify01/`. Each run uses a fresh named PostgreSQL volume. It preserves that volume on cleanup. The regular `gateflow` process and data stay separate.

Add `-Record` to produce a paced browser recording in that run’s `browser-artifacts` folder. Normal runs capture the route and upstream screens after sign-in. Never record the credential file itself.
