# Day 1 data-plane decisions

**Accepted December 22, 2026**

## Immutable YAML routes

Resolve each client request against a validated startup snapshot, using a longest slash-boundary prefix. Build every upstream URI from a named, fixed origin and the incoming path and query. A future control plane must publish an equally validated whole snapshot. Route and policy changes now require a restart.

## Use Redis as the quota authority

Multiple replicas need one quota decision, so keep the state transition and server clock in a single Redis Lua script. Fail closed when Redis cannot answer. This keeps failover from inflating a quota but makes Redis part of readiness and request availability. Dedicated demo Redis state is intentionally ephemeral. [Redis Lua atomic execution](https://redis.io/docs/latest/interact/programmability/eval-intro/)

## Authenticate at the gateway and bound retries

Store only API-key digests and verify JWT claims through Spring Security. Rebuild the upstream identity header from the authenticated result. With HS256, both replicas and the legitimate issuer need access to the signing key. In a separate issuer deployment, prefer asymmetric verification to reduce the distributed signing authority.

Use bounded buffering to resolve upstream status or errors before committing the downstream response. Allow one alternate upstream for eligible bodyless GET or HEAD requests. Disable hidden transport retries to preserve a single network attempt for mutations. Keep breaker state local so an unhealthy endpoint can be skipped without a control-plane call.
