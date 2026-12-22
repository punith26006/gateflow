# Testing and Testcontainers

## From first principles

**Problem.** Unit tests cannot validate every dependency boundary.

**Why GateFlow needs it.** We need evidence for Redis atomicity, SQL persistence, browser behavior and outage recovery.

**Mechanism.** A layered suite combines deterministic invariants, real dependency integration and controlled end-to-end runs.

**Analogy.** Test a brake assembly on a bench, then test the whole vehicle.

**Small example.** A unit key comparison and a Redis burst assert different guarantees.

## In GateFlow

Surefire verifies JVM logic, Failsafe exercises Testcontainers, and the isolated Compose audit drives real clients.

Read [`pom.xml`](../../pom.xml), [`src/redis-it/java/com/gateflow/ratelimit/RedisTokenBucketIT.java`](../../src/redis-it/java/com/gateflow/ratelimit/RedisTokenBucketIT.java), [`demo/control_test.py`](../../demo/control_test.py), [`dashboard/tests/routes.spec.ts`](../../dashboard/tests/routes.spec.ts).

### Read the code line by line

1. [pom.xml:100](../../pom.xml#L100) — ``<id>redis-it</id>``. Select the optional real Redis integration profile.
2. [RedisTokenBucketIT.java:39](../../src/redis-it/java/com/gateflow/ratelimit/RedisTokenBucketIT.java#L39) — ``static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(``. Start the pinned Redis image for an adapter test.
3. [control_test.py:108](../../demo/control_test.py#L108) — ``with ThreadPoolExecutor(max_workers=2) as workers:``. Issue conditional writes concurrently.
4. [routes.spec.ts:20](../../dashboard/tests/routes.spec.ts#L20) — ``async function replicaStatuses(path: string, status: number) {``. Assert browser changes through two independent listeners.

## Engineering implications

- **Data structures and algorithms.** JUnit, Testcontainers, Playwright and controlled process stops.
- **Time and space.** Container startup dominates short integration tests.
- **Concurrency.** Competing requests are needed to observe races in the real authority.
- **Failure behavior.** Separate tool startup failures from assertion and runtime failures.
- **Security.** Test data and credentials are isolated per Compose namespace.
- **Alternative.** Use mocks for boundary simulation while preserving some real dependency tests.
- **Tradeoff.** Real dependencies provide fidelity at higher time cost.

## Practice and interview

Run a unit class, the Redis profile and the audit; list what each proves.

**Question.** Why keep a unit suite when Compose is available?

**Answer.** It is faster for pure rules and makes edge conditions deterministic.
