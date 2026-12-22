package com.gateflow.proxy;

import java.util.concurrent.TimeUnit;

import com.gateflow.resilience.Upstream;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.config.MeterFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
        Gauge.builder("gateflow.upstream.inflight", upstream, node -> node.inFlight().get())
                .tag("upstream", upstream.name()).register(registry);
        Gauge.builder("gateflow.upstream.circuit.state", upstream, node -> switch (node.breaker().getState()) {
            case CLOSED -> 0;
            case OPEN, FORCED_OPEN -> 1;
            case HALF_OPEN -> 2;
            default -> 3;
        }).tag("upstream", upstream.name()).register(registry);
    }

    @Configuration(proxyBeanMethods = false)
    static class TagLimits {
        @Bean
        MeterFilter boundRouteLabels() {
            return MeterFilter.maximumAllowableTags("gateflow.", "route", 128, MeterFilter.deny());
        }
    }
}
