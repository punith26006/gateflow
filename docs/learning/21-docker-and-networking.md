# Docker and networking

## From first principles

**Problem.** A repeatable distributed demo needs several independent processes.

**Why GateFlow needs it.** All dependencies must run on one laptop without publishing their private ports.

**Mechanism.** Compose gives containers DNS on shared networks. Named volumes survive recreation. Port mappings explicitly cross the host boundary.

**Analogy.** A campus has a reception entrance and private staff corridors.

**Small example.** The browser connects to localhost:3001 while PostgreSQL stays on an internal network.

## In GateFlow

The audit tags its own images and uses a distinct network, port set and database volume.

Read [`compose.yaml`](../../compose.yaml), [`demo/manage.py`](../../demo/manage.py).

### Read the code line by line

1. [compose.yaml:4](../../compose.yaml#L4) — ``image: ${GATEFLOW_GATEWAY_IMAGE:-gateflow-local:0.1.0}``. Permit an independently tagged audit build.
2. [compose.yaml:22](../../compose.yaml#L22) — ``GATEFLOW_DB_URL: r2dbc:postgresql://postgres:5432/gateflow``. Use an internal database listener.
3. [compose.yaml:82](../../compose.yaml#L82) — ``ipv4_address: ${GATEFLOW_DB_ADDRESS:-10.77.36.10}``. Preserve the service endpoint across demo database recreation.
4. [manage.py:71](../../demo/manage.py#L71) — ``subprocess.run(["docker", "compose", "--project-name", PROJECT, "--env-file", str(ENV_FILE), *args],``. Keep lifecycle actions in the selected namespace.

## Engineering implications

- **Data structures and algorithms.** Container service graph, TCP listeners, DNS and named volumes.
- **Time and space.** Network hops add latency; the demo topology is a fixed size.
- **Concurrency.** Replicas open independent connections on one Docker host.
- **Failure behavior.** Process isolation does not cover failure of the host machine.
- **Security.** Bind admin and metrics to localhost and keep generated credentials local.
- **Alternative.** Separate Docker hosts or coordinated cluster deployments.
- **Tradeoff.** Local Compose is affordable and reproducible with one common failure domain.

## Practice and interview

Draw host ports and project networks, then verify with docker compose ps.

**Question.** Why can the database survive recreation?

**Answer.** Its named volume outlives the old container and is attached to the replacement.
