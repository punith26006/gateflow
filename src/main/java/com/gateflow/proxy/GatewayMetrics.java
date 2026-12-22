package com.gateflow.proxy;

import java.util.concurrent.TimeUnit;

import com.gateflow.resilience.Upstream;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
final class GatewayMetrics {

    private final MeterRegistry registry;

    GatewayMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void request(String route, String outcome, long startNanos) {
        registry.timer("gateflow.request", "route", route, "outcome", outcome)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    void attempt(String upstream, String outcome) {
        registry.counter("gateflow.upstream.attempt", "upstream", upstream, "outcome", outcome).increment();
    }

    void watch(Upstream upstream) {
        Gauge.builder("gateflow.upstream.available", upstream, value -> switch (value.breaker().getState()) {
            case CLOSED, METRICS_ONLY, DISABLED -> 1;
            default -> 0;
        }).tag("upstream", upstream.name()).description("Whether the local circuit is closed")
                .register(registry);
        upstream.breaker().getEventPublisher().onStateTransition(event ->
                registry.counter("gateflow.breaker.transition", "upstream", upstream.name(),
                        "state", event.getStateTransition().getToState().name()).increment());
    }
}
