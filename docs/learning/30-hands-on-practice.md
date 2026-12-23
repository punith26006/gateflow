# Hands-on practice

## From first principles

**Problem.** Debugging skill comes from testing a prediction and checking evidence.

**Why GateFlow needs it.** You should be able to verify the key invariants after AI access is gone.

**Mechanism.** Set a known initial state, change one condition and compare bounded observations before cleanup.

**Analogy.** A simulator lets a pilot learn failure behavior without risking normal traffic.

**Small example.** Race two authorized revisions and observe one conflict.

## In GateFlow

Start with the isolated audit and deterministic fixtures, then modify one setting in a temporary route.

Read [`demo/audit.ps1`](../../demo/audit.ps1), [`demo/manage.py`](../../demo/manage.py), [`demo/audit_test.py`](../../demo/audit_test.py), [`demo/control_test.py`](../../demo/control_test.py).

### Read the code line by line

1. [audit.ps1:13](../../demo/audit.ps1#L13) — ``GATEFLOW_DEMO_PROJECT = $project``. Select a separate Compose namespace.
2. [manage.py:212](../../demo/manage.py#L212) — ``def check_shared_quota(settings, first, second):``. Run a real quota invariant against both replicas.
3. [audit_test.py:61](../../demo/audit_test.py#L61) — ``def update_under_traffic(checks):``. Observe a live route transition amid ordinary requests.
4. [control_test.py:201](../../demo/control_test.py#L201) — ``def clean(self):``. Clean only the temporary synthetic route IDs.

## Engineering implications

- **Data structures and algorithms.** Temporary fixtures, observed statuses, deadlines and repeatable test seeds.
- **Time and space.** Start with fast unit checks, then larger Compose scenarios when needed.
- **Concurrency.** Join any background requests before deleting fixtures.
- **Failure behavior.** Treat setup and teardown failures as separate observations.
- **Security.** Do not reuse real secrets, user state or third-party systems for exercises.
- **Alternative.** Use component tests when Docker is unavailable.
- **Tradeoff.** Hands-on checks are slower but make surprising interactions observable.

## Practice and interview

Implement a miniature integer token bucket from memory, then compare it with the Lua script.

**Question.** What makes an exercise reproducible?

**Answer.** An isolated target, known inputs, explicit expected outputs and bounded cleanup.
