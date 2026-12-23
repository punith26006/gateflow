# Deployment preparation evidence

December 22, 2026 IST. All cloud preparation used Docker Desktop's Linux engine and isolated Compose project names. The [published repository](https://github.com/punith26006/gateflow) and its [successful hosted CI run](https://github.com/punith26006/gateflow/actions/runs/51037971450) were confirmed again. The new production deployment workflow was checked locally.

| Check | Observed result |
| --- | --- |
| Separate production image build | Built a Java 21 layered gateway, Nginx edge and private admin images, and the Python snapshot writer. Container image inspection confirmed non-root users for all four application images. Gateway dependency layers are separate from application changes. The original runtime target also rebuilt, and the existing demo remained up. |
| Production topology | Compose rendered successfully and started ten services. Config checks confirmed only the edge and loopback administrator bind host ports, with internal gateway, monitoring, database, and backend bridges. Gateway settings contained the file-based configuration path and no inline credential values. |
| Reverse proxy and local TLS | Nginx config validation passed. A client trusted the disposable certificate for the selected hostname, HTTP redirected to the selected HTTPS port, the ACME webroot returned the expected test payload, and the catalog route forwarded successfully. |
| Public and private routes | The public listener returned 404 for control, actuator, internal API, and monitoring paths and rejected an ordinary catalog POST with 405. The private admin console was reachable only through its loopback port and rejected an unauthenticated route-management request with 401. |
| Dashboard | Local Chromium rendered live aggregate values on a 390 px viewport, reported two healthy gateway instances, and exposed no form or management controls. The parallel Python smoke verified certificate trust independently. |
| Linux certificate and secrets | An isolated Linux container ran the bootstrap and installed a fixture certificate. The gateway database secret mode and ownership were `0440`, root and group 10001. The edge key was `0640`, root and group 101. Bootstrap also refused a destination in a trackable checkout directory. |
| Firewall and SSH controls | Shell syntax passed. The UFW script generated restricted TCP 22 plus public 80 and 443 rules in a stubbed test and rejected an unrestricted SSH CIDR. The forced command rejected an unrelated request. This exercise did not apply actual firewall rules. |
| Smoke and rollback | The live stack switched to separate candidate image tags. A deliberately untrusted certificate caused the candidate smoke check to fail. Rollback restored the previous tags on both gateways and the edge and passed the same HTTPS checks. The test used identical app binaries under distinct release tags. |
| Workflow | Actionlint passed both GitHub Actions files. The [hosted Compose preflight](https://github.com/punith26006/gateflow/actions/runs/51092411163) on `be7b31a` passed the production rehearsal script. GitHub recorded the live deployment job as skipped. |

The disposable production test uses these commands. On Windows, specify the existing OpenSSL executable with `--openssl` when it is absent from `PATH`.

```powershell
python -m compileall -q deploy
python deploy/verify_local.py .local/production-rehearsal --project gateflow-prod-test-review
```

The final `gateflow-prod-test-v4` rehearsal exited 0. After forcing a trust failure, it verified the restored previous image tags against fresh Prometheus samples and removed its own containers and networks.

The live VM, provider network enforcement, trusted public certificate renewal and external URL require student account verification and a later deployment. No cloud infrastructure was created and additional spending was ₹0.

## December 23 hardened image rehearsal

The local `gateflow-prod-test-day2patched` project started all ten services with the updated Nginx and Python images. Nginx configuration validation, loopback-only admin authentication, the ACME webroot, trusted HTTPS, the read-only catalog, aggregate status and private route restrictions passed. The candidate failed its intentional certificate trust check. Rollback restored the previous image tags for the edge, administrator console, both gateways, status writer and both upstreams and passed the HTTPS smoke again. Only the disposable project's containers and networks were removed. [Selected audit output](raw/day2-independent.txt)

The [hosted preflight](https://github.com/punith26006/gateflow/actions/runs/51230983675) covers public `11559e7`. The hardened images were built and verified locally after that run.
