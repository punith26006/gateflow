# GateFlow interview notes

| Question | Answer |
| --- | --- |
| 1. Why place a gateway in front of these APIs? | It provides one place for access policy, overload protection, routing and observability across controlled upstreams. |
| 2. How does a reverse proxy differ from a redirect? | The gateway opens the upstream connection and returns the response on the client's connection. A redirect tells the client to make another request. |
| 3. How do you match routes safely? | Validate the raw path, then choose the longest configured prefix on a slash boundary. Build the outgoing URI from a configured origin. |
| 4. Why WebFlux? | Most gateway work waits for upstream, Redis or database I/O. Reactive composition provides cancellation and deadlines without a blocked thread per call. |
| 5. What is backpressure here? | Subscribers constrain reactive demand. Admission permits, bounded connection queues and explicit body caps constrain buffers and pending work above that mechanism. |
| 6. How does the token bucket refill? | Redis time gives elapsed milliseconds. The script adds milli-tokens until capacity, debits one whole token and expires state when it could refill. |
| 7. When would you choose a sliding window? | It enforces an exact count in the last configured interval. A token bucket admits bursts and stores constant state per identity. |
| 8. Why run quota logic in Lua? | Quota admission needs a single read-modify-write across gateways. Redis executes each short script atomically. |
| 9. What happens when Redis fails? | The gateways return 503 for quota-controlled traffic. Readiness reports failure and liveness stays up. |
| 10. What isolates one quota from another? | The key includes deployment namespace, route ID, quota policy, and verified identity. Public requests share an anonymous identity. |
| 11. Why validate issuer and audience? | They constrain which issuer's claims are accepted and whether the JWT was intended for this service. |
| 12. What are hop-by-hop headers? | Connection-specific metadata such as Upgrade and Connection. The proxy removes these and anything named by Connection. |
| 13. Where does SSRF protection come from? | Requests and management edits select named configured origins. Client fields cannot replace the outbound host or port. The proxy does not follow redirects. |
| 14. Why round robin? | It gives each peer a turn without coordination. The atomic cursor remains correct under concurrent requests. |
| 15. When does least connections help? | It steers locally around an endpoint already handling slow requests. Counts are per replica and momentary. |
| 16. How do you handle cancellation? | Reactor propagates cancellation. Admission and in-flight counters release in termination callbacks. Redis may already have committed a debit. |
| 17. How does a breaker recover? | After the open delay, an eligible request becomes a limited half-open probe. Success closes the breaker. |
| 18. What distinguishes timeout and retry? | The timeout bounds one attempt. Retry chooses a separate eligible attempt within the overall deadline. |
| 19. Why avoid retrying POST? | The upstream may have applied the mutation even when its response was lost. The client transport also has automatic retries disabled. |
| 20. Where would idempotency live? | An application should persist an idempotency key with the state change and replay the recorded outcome for duplicates. |
| 21. How do you keep private data out of the cache? | Require an explicitly enabled public GET route, safe request headers, explicit public freshness and supported Vary values. Refuse origin cookies and restrictive directives. |
| 22. How do you read p95? | Ninety-five percent of measured request durations are at or below that sample quantile. Check success throughput and failures alongside it. |
| 23. Why bound metric labels? | Each distinct label set creates a time series. Route labels are limited, and identities, raw targets and credentials are excluded. |
| 24. How does a shared limiter differ from a local one? | Both gateways consult the same Redis key, so adding a replica does not multiply the configured quota. |
| 25. What is readiness versus liveness? | Liveness reflects application state. Readiness also requires Redis and an activated route snapshot. A warm gateway can serve that snapshot while PostgreSQL is offline. |
| 26. How does the gateway handle overload? | Admission rejects instead of queueing unbounded work. Outbound pending acquisitions, request and response sizes, and deadlines are finite. |
| 27. Which failure test is most revealing? | Competing writes to different replicas with the same ETag should have one winner. The smoke test also checks that the loser does not affect the active version. |
| 28. What happens during a route update? | The control plane validates the whole proposal and writes a new revision with compare-and-swap. Each peer polls and atomically swaps its route snapshot. |
| 29. How would you scale to multiple regions? | Decide on global versus regional quotas and version activation semantics first. A single regional Redis or PostgreSQL primary adds latency and a shared failure domain. |
| 30. What limitations remain? | Bounded HTTP/1.1 buffering, passive local breakers, local caching, a single PostgreSQL primary and ephemeral Redis in the demo. |

## Walk the critical code paths

1. **`GatewayHandler.handle`** validates the target and captures the active immutable snapshot. It matches the route and method before authenticating. It obtains one quota decision, reads a capped body, dispatches through `ResponseCache` and writes a sanitized response.
2. **`token-bucket.lua`** reads Redis time and existing tokens. It clamps elapsed time for clock rollback, caps the refill, computes a debit or retry delay, then stores the new state and time-to-full expiry.
3. **`ProxyClient.next`** selects the next candidate. A Resilience4j operator can skip it before transport work. The subscribed attempt increments an in-flight gauge and releases it on termination. Only a bodyless GET/HEAD retains an alternate-attempt budget.
4. **`RouteControl.change`** reads the stored revision and builds a proposal. It validates every route, submits an SQL conditional update and installs the result only if PostgreSQL returns a committed revision. The polling path validates stored documents before installing them.
5. **`dashboard/src/api.ts` and `App.mutate`** send the admin credential and displayed revision. A conflict refreshes the view and closes the stale editor. The UI combines Prometheus data with current route configuration.

## What would change at scale?

1. **More routes.** Move from a full document and linear scan to versioned route artifacts and an indexed prefix structure, preserving snapshot activation.
2. **Many admin writers.** Split configuration by tenant or namespace, add scoped roles, an append-only audit trail and staged validation.
3. **Many identities.** Partition Redis keys by tenant, budget per-tenant memory, and make explicit choices around failover and replication durability.
4. **Large or streaming responses.** Use streaming, backpressure and phase-specific timeouts. A retry must be decided before committing downstream response bytes.
5. **Public deployment.** Terminate TLS, add asymmetric signing and key rotation, isolate the management plane, enforce scoped database permissions, and validate the behavior under controlled workload and failure tests.
