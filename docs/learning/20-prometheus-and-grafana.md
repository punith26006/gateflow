# Prometheus and Grafana

## From first principles

**Problem.** Operators need to explain live traffic, failures, and convergence without inspecting request contents.

**Why GateFlow needs it.** Both replicas must expose useful metrics without credential or identity labels.

**Mechanism.** Micrometer registers metrics. Prometheus scrapes each exporter and stores time series. Grafana queries those series and renders panels.

**Analogy.** A digital tachometer periodically samples an instrument and a display plots its history.

**Small example.** Compare a down direct probe with an open circuit: one tracks the last HEAD result and the other tracks traffic decisions.

## In GateFlow

Management routes expose Actuator. Prometheus scrapes both services and dashboard data uses bounded queries.

Read [`src/main/java/com/gateflow/proxy/GatewayMetrics.java`](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java), [`src/main/java/com/gateflow/proxy/UpstreamHealth.java`](../../src/main/java/com/gateflow/proxy/UpstreamHealth.java), [`infra/prometheus.yml`](../../infra/prometheus.yml), [`src/main/java/com/gateflow/control/ControlApi.java`](../../src/main/java/com/gateflow/control/ControlApi.java).

### Read the code line by line

1. [GatewayMetrics.java:23](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java#L23) — ``registry.timer("gateflow.request", "route", route, "outcome", outcome)``. Record handling duration with route and bounded outcome dimensions.
2. [GatewayMetrics.java:54](../../src/main/java/com/gateflow/proxy/GatewayMetrics.java#L54) — ``return MeterFilter.maximumAllowableTags("gateflow.", "route", 128, MeterFilter.deny());``. Cap distinct route label values.
3. [UpstreamHealth.java:46](../../src/main/java/com/gateflow/proxy/UpstreamHealth.java#L46) — ``Gauge.builder("gateflow.upstream.probe", endpoint.state(), AtomicInteger::get)``. Export the last direct HTTP probe result.
4. [prometheus.yml:6](../../infra/prometheus.yml#L6) — ``metrics_path: /actuator/prometheus``. Fetch each management exporter.
5. [ControlApi.java:129](../../src/main/java/com/gateflow/control/ControlApi.java#L129) — ``query("gateflow_upstream_probe"))``. Expose selected stored samples to the authenticated console.

## Engineering implications

- **Data structures and algorithms.** Counters, timers, histograms, gauges and labeled time series.
- **Time and space.** Memory and compute scale with time-series count, scrape cadence and retention.
- **Concurrency.** A scrape is a time sample, not a barrier between replicas.
- **Failure behavior.** Target probes and scrape freshness separate downstream health from exporter reachability.
- **Security.** Metrics omit identity, path parameters and secret values.
- **Alternative.** Use OpenTelemetry and a centralized backend for additional trace correlation.
- **Tradeoff.** Scraped aggregates are economical but do not give a complete per-request trace.

## Practice and interview

Query up and gateflow_upstream_probe in Prometheus and compare the target labels.

**Question.** Why can Grafana show an older value after recovery?

**Answer.** The series is updated on scrapes, and panels also refresh on their own interval.
