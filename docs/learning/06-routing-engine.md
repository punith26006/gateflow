# Routing engine

## From first principles

**Problem.** Similar paths need deterministic and safe route selection.

**Why GateFlow needs it.** Catalog and orders should get different policies with no accidental prefix overlap.

**Mechanism.** Ordering by prefix length makes the most specific valid route win. A boundary check ensures a whole prefix segment matched.

**Analogy.** A postal sorter prefers the full street address over the neighborhood name.

**Small example.** A /shop route matches /shop/items but not /shopping.

## In GateFlow

The configured routes are validated and sorted into an immutable list before publication.

Read [`src/main/java/com/gateflow/routing/RequestTarget.java`](../../src/main/java/com/gateflow/routing/RequestTarget.java), [`src/main/java/com/gateflow/routing/RouteTable.java`](../../src/main/java/com/gateflow/routing/RouteTable.java), [`src/main/java/com/gateflow/proxy/GatewayHandler.java`](../../src/main/java/com/gateflow/proxy/GatewayHandler.java).

### Read the code line by line

1. [RequestTarget.java:11](../../src/main/java/com/gateflow/routing/RequestTarget.java#L11) — ``if (raw == null || !raw.startsWith("/") || invalidPath(raw, decoded)) {``. Reject ambiguous or unsupported raw paths before matching.
2. [RouteTable.java:42](../../src/main/java/com/gateflow/routing/RouteTable.java#L42) — ``.sorted(Comparator.comparingInt((Route route) -> route.prefix().length()).reversed())``. Build longest-first route ordering.
3. [RouteTable.java:55](../../src/main/java/com/gateflow/routing/RouteTable.java#L55) — ``if (path.startsWith(prefix) && (path.length() == prefix.length() || path.charAt(prefix.length()) == '/')) {``. Require a slash boundary for a longer matching request path.
4. [GatewayHandler.java:65](../../src/main/java/com/gateflow/proxy/GatewayHandler.java#L65) — ``var snapshot = table.current();``. Read one stable snapshot for the request.

## Engineering implications

- **Data structures and algorithms.** Immutable lists of validated routes and atomic snapshot reference.
- **Time and space.** Linear O(R times path comparison) per match for at most 64 routes; sort O(R log R) on activation.
- **Concurrency.** A request trusts its snapshot even if another version activates mid-flight.
- **Failure behavior.** An empty cold table returns 503; a ready table with no match returns 404.
- **Security.** Canonicalization limits ambiguous representations and the origin cannot be user-supplied.
- **Alternative.** Use a trie or indexed prefix map for larger route tables.
- **Tradeoff.** A linear scan is easy to audit for a small bounded route count.

## Practice and interview

Compare /api/catalog and /api/catalogish, then inspect the path-boundary assertion.

**Question.** Why not match the first prefix in input order?

**Answer.** Longest-first matching avoids a broad policy shadowing a narrower route.
