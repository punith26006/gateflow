package com.gateflow.proxy;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;

import static com.gateflow.TestConfig.publicConfig;
import static com.gateflow.TestConfig.route;
import static org.assertj.core.api.Assertions.assertThat;

class AdmissionFilterTest {

    @Test
    void fullAdmissionRejectsAndCancellationReleasesSlot() {
        var config = publicConfig(Map.of("node", URI.create("http://127.0.0.1:8000")),
                List.of(route("orders", "/api/orders", List.of("node"))));
        var registry = new SimpleMeterRegistry();
        var filter = new AdmissionFilter(config, new GatewayMetrics(registry));
        var busy = new ArrayList<Disposable>();
        try {
            for (int i = 0; i < config.limits().maxInFlight(); i++) {
                busy.add(filter.filter(exchange(), ignored -> Mono.never()).subscribe());
            }
            var overloaded = exchange();
            filter.filter(overloaded, ignored -> Mono.error(new AssertionError("Invoked at full capacity"))).block();
            assertThat(overloaded.getResponse().getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(registry.get("gateflow.request").tags("route", "admission", "outcome", "503").timer().count())
                    .isEqualTo(1);
            busy.removeLast().dispose();
            var admitted = exchange();
            filter.filter(admitted, inner -> {
                inner.getResponse().setStatusCode(HttpStatus.OK);
                return inner.getResponse().setComplete();
            }).block();
            assertThat(admitted.getResponse().getStatusCode()).isEqualTo(HttpStatus.OK);
        } finally {
            busy.forEach(Disposable::dispose);
        }
    }

    private static MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/orders"));
    }
}
