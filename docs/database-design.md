# Database design

```mermaid
erDiagram
    ROUTE_CONFIG {
        boolean singleton PK
        bigint revision
        jsonb routes
    }
```

`infra/postgres/001-control.sql` creates one row key, checked true. The document contains at most 64 route objects and the revision is nonnegative. PostgreSQL initializes the table once for the named demo volume. `RouteStore` binds a JSON value and the expected number independently of the SQL source. `RouteControl` validates the whole proposal and uses one conditional UPDATE with RETURNING. The database serializes competing writers to the row and rechecks the expected revision. [PostgreSQL transaction isolation](https://www.postgresql.org/docs/17/transaction-iso.html)

```mermaid
sequenceDiagram
    participant A as Administrator
    participant G as Gateway A
    participant P as PostgreSQL
    participant B as Gateway B
    A->>G: Write proposal with If-Match
    G->>P: Read current revision and document
    G->>G: Validate complete proposal
    G->>P: Update only if expected revision matches
    P-->>G: New committed revision or no row
    G->>G: Atomically activate new snapshot
    B->>P: Poll for a newer revision
    P-->>B: Revision and full document
    B->>B: Validate and activate
```

Both gateways poll every 500 ms when healthy. A request captures one immutable snapshot. The version gap is eventual and can extend during outages. A warm peer serves its last validated document. A cold peer returns 503 until it can activate a persisted snapshot. Redis keys include the quota parameters so old and new quota policies can coexist during rollout.

## Redis token bucket

```mermaid
flowchart TD
    A[Redis TIME] --> B[Load milli-tokens and last update]
    B --> C[Clamp clock gap and refill up to capacity]
    C --> D{At least one token}
    D -- Yes --> E[Debit 1000 milli-tokens]
    D -- No --> F[Compute wait to the next full token]
    E --> G[Store state and expiry]
    F --> G
```

One Redis hash per active route, verified identity and policy. The timestamp and balance share one Lua execution and a time-to-full expiry. A hypothetical 10-token bucket with two tokens per second restores 500 milli-tokens in 250 ms.

## Redis sliding window

```mermaid
flowchart TD
    A[Redis TIME] --> B[Clamp with the newest event]
    B --> C[Remove scores at or before cutoff]
    C --> D{Sorted-set size below capacity}
    D -- Yes --> E[Insert the unique admission event]
    E --> F[Set expiry and admit]
    D -- No --> G[Compute retry from earliest retained event]
```

The exact interval is `(now - window, now]`. Each member is unique even if several requests share a millisecond. The sorted-set removals cost O(log N + M) for N entries and M removed entries. A set holds at most the configured capacity while active. Redis state is ephemeral in the demo and an outage fails requests closed. [Redis script execution](https://redis.io/docs/latest/develop/programmability/eval-intro/)
