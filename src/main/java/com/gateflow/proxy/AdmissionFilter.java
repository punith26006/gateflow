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

    AdmissionFilter(GatewayConfig config) {
        slots = new Semaphore(config.limits().maxInFlight());
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return Mono.defer(() -> {
            if (!slots.tryAcquire()) {
                exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
                exchange.getResponse().getHeaders().setCacheControl("no-store");
                return exchange.getResponse().setComplete();
            }
            return Mono.defer(() -> chain.filter(exchange)).doFinally(ignored -> slots.release());
        });
    }
}
