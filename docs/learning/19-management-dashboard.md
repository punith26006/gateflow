# Management dashboard

## From first principles

**Problem.** An administrator needs to see and edit persistent policy and diagnose replica state.

**Why GateFlow needs it.** The console should represent the actual local control plane and metrics.

**Mechanism.** A TypeScript UI fetches the route representation and sends changes conditional on its revision. A same-origin proxy gives the browser one origin.

**Analogy.** An editor opens a shared document with a version number and refreshes before resolving a conflict.

**Small example.** The console records revision 18, toggles a route, and fetches live upstream probe data.

## In GateFlow

React renders the route table and operational view. Nginx relays the management path; the backend verifies bearer tokens.

Read [`dashboard/src/main.tsx`](../../dashboard/src/main.tsx), [`dashboard/src/api.ts`](../../dashboard/src/api.ts), [`dashboard/nginx.conf`](../../dashboard/nginx.conf).

### Read the code line by line

1. [main.tsx:79](../../dashboard/src/main.tsx#L79) — ``const results = await Promise.allSettled([``. Fetch routes, system state and metrics independently.
2. [main.tsx:74](../../dashboard/src/main.tsx#L74) — ``setSnapshot(previous => previous && previous.revision > next.revision ? previous : next)``. Do not replace a newer route list with a slower older response.
3. [api.ts:37](../../dashboard/src/api.ts#L37) — ``if (options) headers.set('If-Match', `"${options.revision}"`)``. Send the displayed revision with the change.
4. [main.tsx:211](../../dashboard/src/main.tsx#L211) — ``const probe = metrics.probes?.find(item => item.metric.instance === host && item.metric.upstream === upstream)?.value[1]``. Connect live Prometheus probe data to the exact replica and upstream.
5. [nginx.conf:20](../../dashboard/nginx.conf#L20) — ``proxy_next_upstream off;``. Avoid Nginx retrying a failed admin exchange.

## Engineering implications

- **Data structures and algorithms.** React local state, typed transport values, route arrays and revisioned updates.
- **Time and space.** Rendering is linear in visible routes. Sample lookups are small for the two-replica demo.
- **Concurrency.** Polling can overlap; route version gating protects the table.
- **Failure behavior.** Unavailable metrics render as unknown rather than fabricated health. Stale writes show a conflict.
- **Security.** Admin token remains in browser memory; gateway authorizes every request.
- **Alternative.** Use an external IAM-integrated control UI with session management.
- **Tradeoff.** The local console is simple, with one admin role and no general identity lifecycle.

## Practice and interview

Run the Playwright CRUD flow, then manually inspect a narrow viewport.

**Question.** Why does the frontend need the revision if the server already validates the route body?

**Answer.** Validating shape cannot detect that another administrator changed the underlying document.
