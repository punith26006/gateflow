package com.gateflow.proxy;

import java.util.concurrent.Semaphore;

import com.gateflow.config.GatewayConfig;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
final class AdmissionFilter implements WebFilter {

    private final Semaphore slots;
    private final GatewayMetrics metrics;

    AdmissionFilter(GatewayConfig config, GatewayMetrics metrics) {
        slots = new Semaphore(config.limits().maxInFlight());
        this.metrics = metrics;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.defer(() -> {
            if (!slots.tryAcquire()) {
                metrics.request("admission", "503", System.nanoTime());
                exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
                exchange.getResponse().getHeaders().setCacheControl("no-store");
                return exchange.getResponse().setComplete();
            }
            return Mono.defer(() -> chain.filter(exchange)).doFinally(ignored -> slots.release());
        });
    }
}
