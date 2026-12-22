# Versioned PostgreSQL routes

Keep the validated route table in a single bounded PostgreSQL document with a monotonically increasing revision. Perform conditional writes with the revision in the SQL WHERE clause. Replicas use Spring Data R2DBC to poll that document and publish an immutable in-memory snapshot. Apply the same validation to disabled and enabled records. The upstream origin allowlist comes from trusted configuration.

A conflicting writer receives 412 and must fetch the new revision. Database errors fail writes closed and leave existing traffic on its previously validated snapshot. A cold replica waits for the source. Independent polling introduces a short convergence window after a successful write. Use both state endpoints when coordinating a rollout.

The demo uses a separate administrator token alongside API-key and JWT verification for data-plane traffic. The console is served from localhost through a same-origin Nginx proxy. PostgreSQL has a stable address on a dedicated internal network, so recreation preserves its address during a driver's DNS-cache lifetime. A named volume carries routes through database container recreation. A deployment with changing database nodes should provide its own stable database service endpoint.
