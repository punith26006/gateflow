# Troubleshooting

| Symptom | Check | Recovery |
| --- | --- | --- |
| Compose image build fails | Run `docker version` and `docker compose version`; inspect the image build log for Maven or npm errors. | Start the authorized Docker backend, verify registry access and rerun `python demo/manage.py up`. |
| A local port is in use | `Get-NetTCPConnection -State Listen` and the [port map](deployment.md). | Set the corresponding documented port variable or choose a time when the port is free. |
| Admin returns 401 | Verify you are using the admin credential for the current Compose project. | Read the ignored credential file locally and sign in again. Keep credentials out of terminal output and recordings. |
| Write returns 412 | Another writer committed a newer revision. | Read `GET /control/routes`, review the new route and apply the intended change with its ETag. |
| A new path is temporarily 404 | Query `GET /control/state` on both replicas with the admin token. | Wait for convergence and inspect PostgreSQL if one replica stays behind. |
| All quota-controlled requests return 503 | Check readiness and `docker compose --env-file .local/demo.env ps`. | Restore the local Redis service and verify readiness before retesting. |
| Circuit open while probe responds | A recent request failed and the breaker is on cooldown. | Check the failing endpoint and wait for a permitted recovery trial. |
| Browser test cannot find Chromium | Check `PLAYWRIGHT_BROWSERS_PATH` and the Playwright install started from `dashboard/`. | Install the pinned browser using the audit instructions. |
| Audit route volume is still present | Audit teardown intentionally preserves fixtures’ database volume. | Choose a fresh audit run ID. Remove unused volumes only after identifying their ownership and obtaining approval. |
