package com.gateflow.proxy;

import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.gateflow.auth.RequestAuthentication;
import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Route;
import com.gateflow.ratelimit.QuotaLimiter;
import com.gateflow.routing.RequestTarget;
import com.gateflow.routing.RouteTable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

@Configuration(proxyBeanMethods = false)
class GatewayHandler {

    private static final byte[] EMPTY = new byte[0];
    private final GatewayConfig.Limits limits;
    private final RouteTable table;
    private final RequestAuthentication auth;
    private final QuotaLimiter limiter;
    private final ResponseCache cache;
    private final GatewayMetrics metrics;

    GatewayHandler(GatewayConfig config, RouteTable table, RequestAuthentication auth, QuotaLimiter limiter,
                   ResponseCache cache, GatewayMetrics metrics) {
        this.limits = config.limits();
        this.table = table;
        this.auth = auth;
        this.limiter = limiter;
        this.cache = cache;
        this.metrics = metrics;
    }

    @Bean
    RouterFunction<ServerResponse> gatewayRoutes() {
        return RouterFunctions.route(RequestPredicates.path("/control")
                .or(RequestPredicates.path("/control/**")).negate(), this::handle);
    }

    private Mono<ServerResponse> handle(ServerRequest request) {
        long start = System.nanoTime();
        RequestTarget target;
        try {
            target = RequestTarget.from(request.uri());
        } catch (IllegalArgumentException invalid) {
            return measured(error(400, "invalid_path"), "unmatched", start);
        }
        var snapshot = table.current();
        if (!snapshot.ready()) {
            return measured(error(503, "route_snapshot_unavailable"), "unmatched", start);
        }
        Route route = snapshot.match(target.rawPath());
        if (route == null) {
            return measured(error(404, "route_not_found"), "unmatched", start);
        }
        if (!route.methods().contains(request.method())) {
            String allowed = route.methods().stream().map(HttpMethod::name)
                    .sorted(Comparator.naturalOrder()).collect(Collectors.joining(", "));
            return measured(error(405, "method_not_allowed", HttpHeaders.ALLOW, allowed), route.id(), start);
        }
        HttpHeaders incoming = request.headers().asHttpHeaders();
        if (incoming.getContentLength() > limits.requestBytes()) {
            return measured(error(413, "request_body_too_large"), route.id(), start);
        }
        Mono<ServerResponse> result = Mono.defer(() -> auth.authenticate(route.auth(), incoming))
                .flatMap(identity -> limiter.acquire(route, identity.id()).flatMap(decision -> {
                    if (!decision.allowed()) {
                        return error(429, "quota_exceeded", HttpHeaders.RETRY_AFTER,
                                Long.toString(decision.retryAfterSeconds()));
                    }
                    HttpHeaders outbound = ProxyHeaders.request(incoming, identity);
                    return readBody(request).flatMap(body -> cache.forward(snapshot.revision(), route,
                                    new ProxyClient.Request(request.method(), target, outbound, body), incoming))
                            .flatMap(forwarded -> toResponse(forwarded, identity.verified()));
                }))
                .switchIfEmpty(Mono.defer(() -> error(401, "unauthorized", HttpHeaders.WWW_AUTHENTICATE,
                        route.auth() == GatewayConfig.AuthMode.API_KEY ? "ApiKey" : "Bearer")))
                .timeout(limits.requestTimeout())
                .onErrorResume(QuotaLimiter.Unavailable.class, ignored -> error(503, "quota_unavailable"))
                .onErrorResume(DataBufferLimitException.class, ignored -> error(413, "request_body_too_large"))
                .onErrorResume(ProxyClient.Failed.class, failure -> error(failure.status, failure.code))
                .onErrorResume(TimeoutException.class, ignored -> error(504, "request_timeout"));
        return measured(result, route.id(), start);
    }

    private Mono<byte[]> readBody(ServerRequest request) {
        return DataBufferUtils.join(request.exchange().getRequest().getBody(), limits.requestBytes())
                .map(buffer -> {
                    try {
                        byte[] bytes = new byte[buffer.readableByteCount()];
                        buffer.read(bytes);
                        return bytes;
                    } finally {
                        DataBufferUtils.release(buffer);
                    }
                }).defaultIfEmpty(EMPTY);
    }

    private static Mono<ServerResponse> toResponse(ResponseCache.Forwarded forwarded, boolean authenticated) {
        var reply = forwarded.reply();
        var builder = ServerResponse.status(reply.status()).headers(headers -> headers.addAll(reply.headers()));
        if (forwarded.cacheStatus() != null) {
            builder.header("X-GateFlow-Cache", forwarded.cacheStatus());
            if (forwarded.cacheStatus().equals("HIT")) {
                builder.header(HttpHeaders.AGE, Long.toString(forwarded.ageSeconds()));
            }
        }
        if (authenticated) {
            builder.headers(headers -> headers.setCacheControl("no-store"));
        }
        if (reply.body().length == 0) {
            return builder.build();
        }
        return builder.body(BodyInserters.fromDataBuffers(
                Mono.just(DefaultDataBufferFactory.sharedInstance.wrap(reply.body()))));
    }

    private Mono<ServerResponse> measured(Mono<ServerResponse> response, String route, long start) {
        return response.doOnNext(reply -> metrics.request(route, Integer.toString(reply.statusCode().value()), start))
                .doOnError(ignored -> metrics.request(route, "error", start))
                .doOnCancel(() -> metrics.request(route, "cancelled", start));
    }

    private static Mono<ServerResponse> error(int status, String code) {
        return error(status, code, null, null);
    }

    private static Mono<ServerResponse> error(int status, String code, String header, String value) {
        var response = ServerResponse.status(status).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store");
        if (header != null) {
            response.header(header, value);
        }
        return response.bodyValue(Map.of("error", code));
    }
}
