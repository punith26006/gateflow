# GateFlow interview preparation

Work through 15 fundamental, 20 intermediate and 15 advanced questions, then use the Kubernetes and cloud follow-ups. Rehearse the [30-second, two-minute and five-minute explanations](resume.md#30-second-introduction) with the [source walkthrough](learning/SOURCE_CODE_WALKTHROUGH.md) and [final evidence](evidence/FINAL.md).

## Fundamental questions

### 1. Why build your own gateway?

- **Simple.** A gateway centralizes policy at the HTTP boundary.
- **Interview answer.** I built a bounded gateway to demonstrate the whole request path and its failure modes.
- **Technical depth.** Owning the route, quota and proxy paths lets me show real invariants. An established edge proxy remains appropriate for production protocol breadth.
- **Source.** [GatewayHandler.java](../src/main/java/com/gateflow/proxy/GatewayHandler.java)
- **Follow-up.** Which part would you replace first outside a controlled demo?

### 2. Why use WebFlux instead of Spring MVC?

- **Simple.** Proxy work waits on network I/O.
- **Interview answer.** WebFlux composes reactive Redis, R2DBC, and HTTP calls with deadlines and cancellation.
- **Technical depth.** The benefit depends on avoiding blocking calls on event loops and bounding pending work.
- **Source.** [GatewayHandler.java](../src/main/java/com/gateflow/proxy/GatewayHandler.java)
- **Follow-up.** How would a virtual-thread implementation differ?

### 3. What is a Mono?

- **Simple.** It represents zero or one asynchronous value.
- **Interview answer.** GateFlow composes the response as a Mono and subscribes per request.
- **Technical depth.** Completion without a value can represent absent credentials; map transforms a value and flatMap subscribes to another stage.
- **Source.** [RequestAuthentication.java](../src/main/java/com/gateflow/auth/RequestAuthentication.java)
- **Follow-up.** What is the difference between empty and error?

### 4. What does the admission filter do?

- **Simple.** It limits the number of in-flight exchanges.
- **Interview answer.** A semaphore rejects overload immediately and releases on termination.
- **Technical depth.** It wraps the WebFlux chain, including cancellation. Rejected requests now get an admission status series.
- **Source.** [AdmissionFilter.java](../src/main/java/com/gateflow/proxy/AdmissionFilter.java)
- **Follow-up.** Why not queue until a permit is free?

### 5. What is backpressure in this proxy?

- **Simple.** Consumers constrain demand rather than accepting infinite work.
- **Interview answer.** Reactive demand is complemented by explicit byte and connection limits.
- **Technical depth.** The code buffers bounded bodies; it does not claim to stream arbitrarily large payloads.
- **Source.** [GatewayHandler.java](../src/main/java/com/gateflow/proxy/GatewayHandler.java)
- **Follow-up.** What does join do on error or cancellation?

### 6. How does HTTP reverse proxying work?

- **Simple.** The gateway accepts one connection and starts another.
- **Interview answer.** The gateway forwards approved method, path, headers and content to a trusted origin.
- **Technical depth.** Separating URI authority from request path prevents clients from directly selecting destinations.
- **Source.** [RequestTarget.java](../src/main/java/com/gateflow/routing/RequestTarget.java)
- **Follow-up.** How is it different from a redirect?

### 7. How do you match a route?

- **Simple.** The longest complete prefix wins.
- **Interview answer.** I validate the path, then scan a longest-first immutable list with slash-boundary matching.
- **Technical depth.** The small route cap makes a linear scan easy to audit and avoids prefix collisions.
- **Source.** [RouteTable.java](../src/main/java/com/gateflow/routing/RouteTable.java)
- **Follow-up.** What happens for a near match or no match?

### 8. How do you prevent arbitrary outbound destinations?

- **Simple.** Requests choose configured names, not URLs.
- **Interview answer.** Operators configure fixed upstream origins and managed routes select names.
- **Technical depth.** Path validation and disabled redirects preserve the authority boundary; network DNS still requires operator trust.
- **Source.** [GatewayConfig.java](../src/main/java/com/gateflow/config/GatewayConfig.java)
- **Follow-up.** What would a network egress policy add?

### 9. How does an API key identify a client?

- **Simple.** A configured digest maps to one identity.
- **Interview answer.** I compare a digest for an opaque high-entropy key and forward only the derived identity.
- **Technical depth.** The app does not need plaintext API keys in its configured key table, and evaluation stays local.
- **Source.** [RequestAuthentication.java](../src/main/java/com/gateflow/auth/RequestAuthentication.java)
- **Follow-up.** How would you support planned key rotation?

### 10. Which JWT claims and settings matter?

- **Simple.** Signature, time, issuer and audience matter.
- **Interview answer.** The decoder pins HS256 and checks validity times, expected issuer and audience, and a bounded subject.
- **Technical depth.** A library handles signature verification. JWT authorization is limited to the configured identity and route policy.
- **Source.** [RequestAuthentication.java](../src/main/java/com/gateflow/auth/RequestAuthentication.java)
- **Follow-up.** Why does a valid signature not alone authorize a route?

### 11. How is administrator access secured?

- **Simple.** It uses a separate credential.
- **Interview answer.** The control routes require the administrator bearer token and revision preconditions for writes.
- **Technical depth.** The token is checked at the backend independently of the browser. Ordinary API credentials do not grant route editing.
- **Source.** [ControlApi.java](../src/main/java/com/gateflow/control/ControlApi.java)
- **Follow-up.** How would you introduce administrator roles?

### 12. Why remove hop-by-hop headers?

- **Simple.** They describe one HTTP connection.
- **Interview answer.** The proxy strips the known hop fields and Connection-nominated headers.
- **Technical depth.** Outbound framing is rebuilt from the buffered body and specific identity fields are recreated only after verification.
- **Source.** [ProxyHeaders.java](../src/main/java/com/gateflow/proxy/ProxyHeaders.java)
- **Follow-up.** Which fields are end-to-end?

### 13. Why Redis for quota?

- **Simple.** Both instances need the same mutable quota state.
- **Interview answer.** One Redis key coordinates quota for the route and verified identity across replicas.
- **Technical depth.** The hot path trades a remote I/O dependency for a common admission authority.
- **Source.** [RedisTokenBucket.java](../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java)
- **Follow-up.** What changes if each replica only uses local memory?

### 14. Why execute quota logic in Lua?

- **Simple.** Multiple Redis commands could interleave across clients.
- **Interview answer.** One short Lua invocation reads, checks, debits, and sets expiry atomically.
- **Technical depth.** Atomicity is scoped to Redis execution on the authoritative node and does not bypass outages or persistence tradeoffs.
- **Source.** [token-bucket.lua](../src/main/resources/lua/token-bucket.lua)
- **Follow-up.** What does atomicity promise when the caller times out?

### 15. How does the token bucket refill?

- **Simple.** Elapsed time restores a capped balance.
- **Interview answer.** Use Redis TIME, integer milli-tokens, and a bounded refill before debiting a whole token.
- **Technical depth.** Expiry follows time-to-full so idle entries can be reconstructed safely. A backward wall clock is clamped.
- **Source.** [token-bucket.lua](../src/main/resources/lua/token-bucket.lua)
- **Follow-up.** How do you get Retry-After out of a fractional deficit?

## Intermediate questions

### 16. What makes the sliding window exact?

- **Simple.** It counts admitted events inside a trailing interval.
- **Interview answer.** A sorted set retains events in (now minus window, now], with a unique member per event.
- **Technical depth.** Expire old scores, check cardinality and insert within one script, with bounded capacity.
- **Source.** [sliding-window.lua](../src/main/resources/lua/sliding-window.lua)
- **Follow-up.** Why do equal milliseconds require unique members?

### 17. How do two instances share the same quota?

- **Simple.** Same key and authority.
- **Interview answer.** Both gateways derive the same policy- and identity-specific Redis key and run the same atomic transition.
- **Technical depth.** The live split burst verified combined admissions and independent identity state under concurrency.
- **Source.** [RedisTokenBucket.java](../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java)
- **Follow-up.** What happens if a quota policy changes on only one replica briefly?

### 18. What happens when Redis fails?

- **Simple.** The gateway cannot safely spend a quota token.
- **Interview answer.** The data-plane request returns 503 and readiness reflects quota store unavailability.
- **Technical depth.** Falling back to local allowances would change the invariant. An already-committed debit might be invisible to the caller.
- **Source.** [GatewayHandler.java](../src/main/java/com/gateflow/proxy/GatewayHandler.java)
- **Follow-up.** Why keep liveness up?

### 19. How does round robin remain thread-safe?

- **Simple.** One atomic cursor serializes each starting position.
- **Interview answer.** An AtomicInteger rotates an immutable candidate list.
- **Technical depth.** Selection order is local and starting-slot fairness is distinct from final-response order.
- **Source.** [RoundRobin.java](../src/main/java/com/gateflow/balance/RoundRobin.java)
- **Follow-up.** Can observed traffic be uneven after a failure?

### 20. What does least connections count here?

- **Simple.** It counts active upstream attempts.
- **Interview answer.** Each replica samples current in-flight attempts and uses round robin for ties.
- **Technical depth.** The count brackets subscription and terminal cleanup, rather than measuring idle pooled sockets.
- **Source.** [ProxyClient.java](../src/main/java/com/gateflow/proxy/ProxyClient.java)
- **Follow-up.** What if both replicas choose the same apparently idle endpoint?

### 21. What does a circuit breaker do?

- **Simple.** It protects callers from repeated backend failures.
- **Interview answer.** Recent outcomes open the local circuit, then a half-open request checks recovery.
- **Technical depth.** The breaker gates network subscription independently from direct HTTP probe reporting.
- **Source.** [Upstream.java](../src/main/java/com/gateflow/resilience/Upstream.java)
- **Follow-up.** Can an upstream return a healthy HEAD while its circuit remains open?

### 22. What is the difference between probe and breaker?

- **Simple.** They observe different evidence.
- **Interview answer.** A probe checks a configured HEAD path; the breaker uses actual proxied outcomes.
- **Technical depth.** I expose the states separately because a basic service response does not prove a particular application route is healthy.
- **Source.** [UpstreamHealth.java](../src/main/java/com/gateflow/proxy/UpstreamHealth.java)
- **Follow-up.** What if a peer has never received traffic?

### 23. How are timeouts layered?

- **Simple.** Socket, attempt and handler ceilings cover different waits.
- **Interview answer.** The client bounds connection and attempt time, while the handler bounds total processing.
- **Technical depth.** Retry consumes the remaining outer budget; a cancellation can't undo a mutation that a peer already accepted.
- **Source.** [ProxyClient.java](../src/main/java/com/gateflow/proxy/ProxyClient.java)
- **Follow-up.** Where is a slow outbound write bounded?

### 24. How do you prevent duplicate POST requests?

- **Simple.** The gateway does not replay mutations.
- **Interview answer.** Disable automatic transport retry and allow one alternate only for bodyless GET or HEAD.
- **Technical depth.** A disconnected or timed-out client still cannot infer whether an upstream committed. Client retries require application idempotency.
- **Source.** [ProxyClient.java](../src/main/java/com/gateflow/proxy/ProxyClient.java)
- **Follow-up.** Where should an idempotency key be persisted?

### 25. Why cache only public GET?

- **Simple.** Shared entries must be safe for other callers.
- **Interview answer.** Opt in per route, require eligible origin freshness, and exclude credentials and unsupported variants.
- **Technical depth.** The key uses effective selectors and a revision. A cache hit still consumes the route quota.
- **Source.** [ResponseCache.java](../src/main/java/com/gateflow/proxy/ResponseCache.java)
- **Follow-up.** Why does the cache use forwarded rather than raw selectors?

### 26. How is route configuration persisted?

- **Simple.** PostgreSQL holds a versioned document.
- **Interview answer.** Write a complete validated document using a conditional UPDATE on the prior revision.
- **Technical depth.** A database row is the shared serialization point, and R2DBC keeps it off the blocking request path.
- **Source.** [RouteStore.java](../src/main/java/com/gateflow/control/RouteStore.java)
- **Follow-up.** Why choose one document instead of normalized rows?

### 27. What if PostgreSQL is unavailable?

- **Simple.** Warm and cold gateways have different knowledge.
- **Interview answer.** Warm gateways use their last valid route snapshot. Cold gateways reject until they obtain one.
- **Technical depth.** Control writes and source readings still depend on the database. The isolated cold-and-warm outage test verifies the distinction.
- **Source.** [RouteControl.java](../src/main/java/com/gateflow/control/RouteControl.java)
- **Follow-up.** What does source health mean versus readiness?

### 28. How do live updates propagate?

- **Simple.** Each replica polls for a newer version.
- **Interview answer.** A committed revision is validated and installed into an immutable snapshot, with eventual convergence.
- **Technical depth.** Requests see one version from start to finish. The admin write response is not a cross-replica barrier.
- **Source.** [RouteTable.java](../src/main/java/com/gateflow/routing/RouteTable.java)
- **Follow-up.** What if an old poll finishes after a newer one?

### 29. How do metrics stay bounded?

- **Simple.** Metric dimensions are controlled labels.
- **Interview answer.** I record configured route and upstream names plus outcomes and cap distinct route values.
- **Technical depth.** Avoid identity, host input and raw request query labels. Admission failures have their own route label.
- **Source.** [GatewayMetrics.java](../src/main/java/com/gateflow/proxy/GatewayMetrics.java)
- **Follow-up.** What does the route-label cap trade off?

### 30. Which test would you demonstrate first?

- **Simple.** The split quota burst makes the invariant visible.
- **Interview answer.** I run the two-port fresh-identity burst and compare combined successes and 429s with configured capacity.
- **Technical depth.** Then show a real control-plane conflict or an upstream outage instead of extrapolating from throughput.
- **Source.** [manage.py](../demo/manage.py)
- **Follow-up.** What exactly did the burst prove?

### 31. How would HTTP/2 change the design?

- **Simple.** Streams can multiplex on one TCP connection.
- **Interview answer.** I would retain per-stream admission and cancellation rather than equating sockets with requests.
- **Technical depth.** Protocol-specific header rules, stream resets and streaming body flow control would need dedicated tests.
- **Source.** [AdmissionFilter.java](../src/main/java/com/gateflow/proxy/AdmissionFilter.java)
- **Follow-up.** Would least connections still count sockets?

### 32. How would you handle streaming payloads?

- **Simple.** Don't aggregate an unbounded body.
- **Interview answer.** Stream with backpressure and decide whether a retry is possible before response bytes are committed.
- **Technical depth.** Once data has been sent downstream, an alternate cannot transparently replace the original response.
- **Source.** [GatewayHandler.java](../src/main/java/com/gateflow/proxy/GatewayHandler.java)
- **Follow-up.** Which current limit and tests would need redesign?

### 33. How do you pick server thread counts?

- **Simple.** Start with available CPUs and profiling.
- **Interview answer.** Keep event-loop work short, observe CPU and queues, and avoid injecting blocking work.
- **Technical depth.** Java heaps, direct buffers, kernel socket buffers and worker counts must fit the container budget.
- **Source.** [Dockerfile](../dashboard/Dockerfile)
- **Follow-up.** How would you locate event-loop stalls?

### 34. What is the hardest recovery bug you saw?

- **Simple.** A warm connection path could retain an old database address after recreation.
- **Interview answer.** The earlier audit reproduced warm failure with a cold peer recovering; a dedicated stable database endpoint fixed the demo case.
- **Technical depth.** A long-lived DNS cache and an endpoint that changes as a container is recreated make local endpoint assumptions visible. The deployment records the stable endpoint rather than assuming live multi-node DB failover.
- **Source.** [compose.yaml](../compose.yaml)
- **Follow-up.** How would you handle address changes outside the demo?

### 35. How would you scale GateFlow across regions?

- **Simple.** Choose quota consistency before choosing infrastructure.
- **Interview answer.** Use regional cells and decide whether quotas are strict global, partitioned, or eventually reconciled.
- **Technical depth.** A single authority across regions adds latency and a failure domain. Separate end-user workload from the management update path.
- **Source.** [RedisTokenBucket.java](../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java)
- **Follow-up.** What happens during a network partition?

## Advanced questions

### 36. What would you do before production deployment?

- **Simple.** Start with stronger boundary controls and independent failure domains.
- **Interview answer.** Use a hardened edge, TLS, scoped admin identity, managed credentials, dependency review and multi-host fault tests.
- **Technical depth.** Add verified request protocol limits, resilient state persistence, audited rollout and capacity planning. The local benchmark is evidence for this fixture only.
- **Source.** [GatewayConfig.java](../src/main/java/com/gateflow/config/GatewayConfig.java)
- **Follow-up.** Which risk would you address first?

### 37. When does fail-closed quota become costly?

- **Simple.** Redis failure becomes traffic failure.
- **Interview answer.** It preserves an explicit invariant at the cost of request availability.
- **Technical depth.** Fallback needs a clearly defined weaker policy, such as reserved emergency quotas, and separate correctness evidence.
- **Source.** [RedisTokenBucket.java](../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java)
- **Follow-up.** How does this differ from retaining a route snapshot?

### 38. What does atomic Lua not guarantee?

- **Simple.** Atomicity is not durability or exactly-once delivery.
- **Interview answer.** A timed-out script may have already debited the bucket.
- **Technical depth.** Use careful retries and identify where leadership, persistence or replication could reset counters. The demo Redis is ephemeral.
- **Source.** [token-bucket.lua](../src/main/resources/lua/token-bucket.lua)
- **Follow-up.** Would you retry the same debit blindly?

### 39. How would Redis Cluster affect keys?

- **Simple.** Script keys must share a suitable slot.
- **Interview answer.** The current operation uses one key per decision, making key-local execution feasible.
- **Technical depth.** Distribution across identities changes total shard load, while one hot public key remains on one shard.
- **Source.** [RedisTokenBucket.java](../src/main/java/com/gateflow/ratelimit/RedisTokenBucket.java)
- **Follow-up.** How could one anonymous route become a hot key?

### 40. How is sliding-window memory bounded?

- **Simple.** Store only admitted events up to capacity.
- **Interview answer.** A set keeps at most the configured count per active identity and expires eventually.
- **Technical depth.** Total memory still grows across active identities and must be constrained at service level. Bounds per key do not enforce a global identity budget.
- **Source.** [sliding-window.lua](../src/main/resources/lua/sliding-window.lua)
- **Follow-up.** When is an approximate window appropriate?

### 41. How could you evolve the route schema?

- **Simple.** Separate write contention from activation.
- **Interview answer.** Move routes toward versioned artifacts or namespaced batches if concurrent writers dominate.
- **Technical depth.** Keep headers, destination validation and atomic activation even if PostgreSQL changes from one JSON document to several rows.
- **Source.** [RouteStore.java](../src/main/java/com/gateflow/control/RouteStore.java)
- **Follow-up.** How would you roll back while keeping revisions monotonic?

### 42. What does one winner in PostgreSQL rely on?

- **Simple.** The expected revision is part of the SQL predicate.
- **Interview answer.** Both clients may read the same number, but only the row update that still matches that number succeeds.
- **Technical depth.** A second concurrent writer is serialized and re-evaluates its predicate against the newer row, yielding no returned result.
- **Source.** [RouteStore.java](../src/main/java/com/gateflow/control/RouteStore.java)
- **Follow-up.** Why is an application-side check alone insufficient?

### 43. What if a saved route works on A and not B yet?

- **Simple.** Publication is eventual across replicas.
- **Interview answer.** Compare both active revisions and wait for the newer peer, rather than treating the write as a global barrier.
- **Technical depth.** A replica can stay stale during an outage and an already-started request can legitimately use the previous snapshot.
- **Source.** [RouteControl.java](../src/main/java/com/gateflow/control/RouteControl.java)
- **Follow-up.** How would you implement an explicit activation barrier?

### 44. Could a local cache make a route update look stale?

- **Simple.** Cached entries need to match the current policy generation.
- **Interview answer.** The key includes the active revision so activated rules do not reuse prior entries.
- **Technical depth.** This conservatively invalidates otherwise unchanged entries on every revision per replica and trades hits for a simpler boundary.
- **Source.** [ResponseCache.java](../src/main/java/com/gateflow/proxy/ResponseCache.java)
- **Follow-up.** How would you use per-route generations safely?

### 45. When can least connections make a worse choice?

- **Simple.** Its counts are incomplete and time-sensitive.
- **Interview answer.** It sees only a sample of local active attempts and cannot observe the other replica’s load.
- **Technical depth.** Counter sampling may cause herd choices and treats requests of unequal weight the same. A stable tie rotation helps fairness.
- **Source.** [ProxyClient.java](../src/main/java/com/gateflow/proxy/ProxyClient.java)
- **Follow-up.** What would power-of-two choices improve?

### 46. Why sample CPU and memory with k6?

- **Simple.** Latency and error rates alone do not locate saturation.
- **Interview answer.** Resource readings narrow hypotheses about CPU, memory and service bottlenecks.
- **Technical depth.** One Docker stats sample is not a profiling trace; it sits alongside raw per-run summaries and known background activity.
- **Source.** [run.py](../benchmarks/run.py)
- **Follow-up.** What additional trace would prove a CPU hotspot?

### 47. How would you interpret a high RPS failure trial?

- **Simple.** Fast denials inflate total completions.
- **Interview answer.** Use successful RPS, success latency and status volume together.
- **Technical depth.** The historical high-VU single-gateway trial rejected many requests; total RPS is not useful capacity by itself.
- **Source.** [run.js](../benchmarks/run.js)
- **Follow-up.** What would an open-arrival workload reveal?

### 48. How do you test progress under concurrent edits?

- **Simple.** Exercise behavior through both replicas while writes happen.
- **Interview answer.** The audit sends normal paths during a live route move and checks expected status transitions.
- **Technical depth.** Because convergence is eventual, permit either valid generation during transition and require the final result on both replicas.
- **Source.** [audit_test.py](../demo/audit_test.py)
- **Follow-up.** What would constitute an invalid transient result?

### 49. How do you diagnose a suspected connection leak?

- **Simple.** Look for counts that fail to fall after activity stops.
- **Interview answer.** Observe the per-upstream in-flight gauge and run cancellation/failure cases.
- **Technical depth.** Correlate with pool and socket state. A held active slot can reflect a slow peer or leaked lifecycle accounting.
- **Source.** [ProxyClientTest.java](../src/test/java/com/gateflow/proxy/ProxyClientTest.java)
- **Follow-up.** How do you distinguish idle pooled connections from active work?

### 50. What did you learn from the security review?

- **Simple.** The cache key must reflect the request the upstream sees.
- **Interview answer.** I aligned effective selectors and revision with storage and added regression coverage.
- **Technical depth.** Reviewing the boundary exposed a metadata consistency gap. Defensive tests assert the corrected invariant, and no complete security claim follows.
- **Source.** [ResponseCacheTest.java](../src/test/java/com/gateflow/proxy/ResponseCacheTest.java)
- **Follow-up.** What remains dependent on correct origin metadata?

## Kubernetes and cloud follow-ups

### 51. Why can a pod be live while it is unready?

Liveness asks whether Kubernetes should restart the process. Readiness asks whether a Service should send it traffic. A gateway can still answer its liveness endpoint while Redis is unavailable. Readiness fails so Service traffic stops, and the running process can reconnect without restarting. [Gateway probes](../charts/gateflow/templates/gateway.yaml)

### 52. Why does adding replicas leave a shared quota unchanged?

The replicas use the same Redis authority, quota namespace and policy key. Extra pods add routing capacity. Redis makes the read, refill and debit one atomic operation, so a 12-token burst remains 12 across all participating replicas. [Quota test](../k8s/probe.py)

### 53. How do resource requests affect HPA?

CPU utilization is measured relative to the requested CPU, so a 50m request and a 65% target imply about 32.5m per pod. The controller observes CPU samples and adjusts desired replicas within bounds. A small request makes a lab scale event visible and may be inappropriate for a production workload. [HPA](../charts/gateflow/templates/availability.yaml)

### 54. What does a rolling update actually guarantee?

`maxUnavailable: 0` keeps the Deployment from deliberately dropping available replicas below its target during replacement. Endpoint propagation, existing connections, a slow startup and backend failure can still affect requests. Keep load-generator drops, HTTP 429 and unexpected failures separate when judging a rollout. [Measured runs](evidence/KUBERNETES.md)

### 55. Why do you test policy on the selected cluster?

The Kubernetes API accepts NetworkPolicy objects regardless of the data plane's ability to enforce them. I test that an approved client can use the gateway while another client cannot reach either the data or metrics port. A controller error or mixed reachability requires investigation before shipping. [NetworkPolicy](../charts/gateflow/templates/network.yaml)

### 56. Why keep Terraform and Helm separate?

Terraform owns VPC and Kubernetes infrastructure. Helm installs workloads after authenticated cluster access exists. Separate lifecycles avoid bootstrapping a workload provider against a cluster that has yet to exist, and keep account credentials out of chart values. [Terraform configuration](../infra/terraform/digitalocean/main.tf)
