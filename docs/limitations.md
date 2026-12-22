# Known limits

- The deployable scope is a controlled, buffered HTTP/1.1 demo. Streaming large bodies, WebSockets, CONNECT and general edge-proxy hardening are outside the verified contract.
- Both replicas run in one Docker VM. Stopping a process verifies local recovery, not independent host failures, network partition tolerance or cross-region behavior.
- Redis and PostgreSQL each use one demo instance. Redis quota state is ephemeral. PostgreSQL persists in its named volume and uses a stable service address within the demo control network.
- Configuration publication is atomic per replica and eventual across replicas. A warm replica can serve stale configuration while PostgreSQL is unavailable. Cold replicas wait for a validated snapshot.
- Least-connections counts, probes, breakers and cache entries are local. A successful HEAD probe does not establish that an application endpoint is healthy. Probes inform observability, while the request breaker controls routing.
- Quota decrements can survive a canceled request or a timeout after Redis committed. Mutations are never replayed automatically by GateFlow; an application-level idempotency contract is needed for client retries.
- Local access uses generated credentials and localhost bindings. Public deployment would require TLS, stronger admin IAM and a network perimeter.
- Benchmarks are workload and machine specific. Historical 100-VU gateway trials had substantial errors. Raw data supports reporting failure rates and successful throughput with each result.
