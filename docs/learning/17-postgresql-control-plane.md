# PostgreSQL control plane

## From first principles

**Problem.** Administrators need to edit policy without losing changes when a replica restarts.

**Why GateFlow needs it.** Two gateways must read persisted policy and reject conflicting writes.

**Mechanism.** A short transaction updates a row only when the expected revision matches, so one competing writer wins.

**Analogy.** Two editors work from version 7; the first saves version 8 and the second must reopen it.

**Small example.** A PUT with If-Match version 7 should fail after another admin has committed version 8.

## In GateFlow

RouteStore uses reactive R2DBC and one document with a monotonically increasing revision.

Read [`infra/postgres/001-control.sql`](../../infra/postgres/001-control.sql), [`src/main/java/com/gateflow/control/RouteStore.java`](../../src/main/java/com/gateflow/control/RouteStore.java), [`src/main/java/com/gateflow/control/RouteControl.java`](../../src/main/java/com/gateflow/control/RouteControl.java).

### Read the code line by line

1. [001-control.sql:2](../../infra/postgres/001-control.sql#L2) — ``singleton boolean PRIMARY KEY DEFAULT true CHECK (singleton),``. Schema permits only one authoritative document row.
2. [RouteStore.java:44](../../src/main/java/com/gateflow/control/RouteStore.java#L44) — ``return db.sql("UPDATE route_config SET revision = revision + 1, routes = :routes "``. Atomic SQL changes revision and document together.
3. [RouteStore.java:46](../../src/main/java/com/gateflow/control/RouteStore.java#L46) — ``.bind("expected", expected).bind("routes", encode(routes))``. Bind the version separately from SQL source.
4. [RouteControl.java:118](../../src/main/java/com/gateflow/control/RouteControl.java#L118) — ``List<Route> active = validate(proposal);``. Validate the full snapshot before trying to commit.
5. [RouteControl.java:113](../../src/main/java/com/gateflow/control/RouteControl.java#L113) — ``return Mono.error(new Rejected(412, "revision_conflict"));``. Return a conflict for a stale precondition.

## Engineering implications

- **Data structures and algorithms.** One JSONB document, SQL row lock, version predicate and connection pool.
- **Time and space.** Admin write validates O(R) routes plus bounded sorting and JSON encoding. Data requests read no database rows.
- **Concurrency.** Compare-and-swap ensures one winner for the same expected revision.
- **Failure behavior.** Pool and network failures stop writes, while warm route tables can continue serving.
- **Security.** Administrator credentials are isolated from the data plane. SQL uses parameter binding.
- **Alternative.** Store routes as individual normalized rows, with versioned publication.
- **Tradeoff.** Replacing the full document is simple and consistent for a small route count but not ideal for many independent tenants.

## Practice and interview

Run control_test.py in audit mode and inspect the expected conflict status.

**Question.** Why is a transaction implicit in an individual UPDATE enough here?

**Answer.** The version predicate and the replacement both operate on the same PostgreSQL row in one statement.
