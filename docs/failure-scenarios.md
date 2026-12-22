# Distributed failure verification

The fault suite targets a separate Compose project and a database volume created for the audit. The lightweight JVM fixtures cover exact subscription and transport behavior. Both types of evidence appear in [FINAL.md](evidence/FINAL.md). These are process failures on one host and one Docker VM.

| # | Scenario | Expected and asserted behavior | Recovery evidence |
| --- | --- | --- | --- |
| 1 | Upstream A unavailable | Both gateway listeners return 200 from B for the synthetic GET. Prometheus shows A’s direct probe drop on both gateways. | Restart A and observe both A probes respond. `demo/audit_test.py`. |
| 2 | Upstream B unavailable | Both gateway listeners return 200 from A. Both B probes drop. | Restart B and observe both B probes respond. `demo/audit_test.py`. |
| 3 | All upstreams unavailable | Gateway returns a bounded 502/503/504 and the failed path reaches open-circuit rejection. | Both restarted upstreams return to the served set. `demo/manage.py smoke --faults`. |
| 4 | Redis unavailable | Both gateways issue quota-unavailable 503, readiness 503 and liveness 200. | Restore Redis and expect normal proxy responses and ready replicas. `demo/manage.py`. |
| 5 | PostgreSQL unavailable | Admin writes fail. Warm reads use last committed policy; a cold replica has 503 until loading configuration. | Recreate PostgreSQL with its volume and compare both active revisions. `demo/control_test.py`. |
| 6 | Gateway A stops | A’s local listener becomes unavailable and B serves the catalog request. | Keep B available while A is stopped. `demo/audit_test.py`. |
| 7 | Gateway A restarts | Readiness waits for a valid source and Redis. Both replicas serve after A reloads. | Compare active revisions and both catalog responses. `demo/audit_test.py`. |
| 8 | Requests arrive on both ports | The same verified identity spends from one Redis quota, so splitting traffic does not increase the allowance. | A distinct identity or elapsed refill gets capacity. `demo/manage.py`. |
| 9 | Client exhausts quota | Both gateways return 429 where the shared balance is exhausted. Each denial carries Retry-After. | Verify a refill permits a later request. `demo/manage.py`. |
| 10 | Invalid control proposal | The control API returns 400 for an invalid policy and leaves the prior revision active. | A later valid revision still activates. `demo/control_test.py`. |
| 11 | Live route move during traffic | Both gateways serve the old target before commit and new target after convergence. Transition observations stay within allowed generation statuses. | After convergence both return 404 on old path and 200 on the new path. `demo/audit_test.py`. |
| 12 | Upstream exceeds deadline | Both slow candidate attempts terminate and the client receives bounded HTTP 504. | Regular upstream requests resume. `demo/manage.py`, `ProxyClientTest`. |
| 13 | Breaker open and recovery | Consecutive relevant outcomes open the circuit, blocking attempts until an eligible half-open trial. | A successful recovery attempt closes the circuit. `ProxyClientTest` plus live stop/restart. |
| 14 | Client cancels active work | Closing a live client socket during a slow proxied GET released the upstream attempt and incremented the cancellation metric. | The subsequent GET succeeded. `demo/audit_test.py --request-faults-only`, `AdmissionFilterTest`, `ProxyClientTest`. |
| 15 | Mutation encounters upstream failure | A valid slow POST received 504 and added exactly one upstream timeout, with zero remaining upstream load. | The gateway surfaced the failure without replay. `demo/audit_test.py --request-faults-only` and `ProxyClientTest`. |

A Compose service stop checks behavior under local unavailability. The suite does not establish network partition tolerance, cross-host failover, replicated datastore durability, or production throughput.
