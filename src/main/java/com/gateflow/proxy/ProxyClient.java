package com.gateflow.proxy;

import java.util.HashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.gateflow.balance.RoundRobin;
import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Balance;
import com.gateflow.config.GatewayConfig.Route;
import com.gateflow.resilience.Upstream;
import com.gateflow.routing.RequestTarget;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import io.netty.channel.ChannelOption;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

@Component
final class ProxyClient {

    private static final byte[] EMPTY = new byte[0];
    private final GatewayConfig.Limits limits;
    private final GatewayMetrics metrics;
    private final WebClient client;
    private final Map<String, Upstream> upstreams;
    private final Cache<PoolKey, RoundRobin<Upstream>> rotations = Caffeine.newBuilder().maximumSize(128).build();

    ProxyClient(GatewayConfig config, ConnectionProvider upstreamConnections, GatewayMetrics metrics) {
        this.limits = config.limits();
        this.metrics = metrics;
        var nodes = new HashMap<String, Upstream>();
        config.upstreams().forEach((name, uri) -> {
            var upstream = new Upstream(name, uri);
            metrics.watch(upstream);
            nodes.put(name, upstream);
        });
        this.upstreams = Map.copyOf(nodes);
        HttpClient transport = HttpClient.create(upstreamConnections)
                .resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)).cacheNegativeTimeToLive(Duration.ZERO))
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, Math.toIntExact(limits.connectTimeout().toMillis()))
                .responseTimeout(limits.attemptTimeout())
                .followRedirect(false)
                .disableRetry(true);
        this.client = WebClient.builder().clientConnector(new ReactorClientHttpConnector(transport))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(limits.responseBytes()))
                .build();
    }

    Mono<Reply> forward(Route route, Request request) {
        return Mono.defer(() -> {
            boolean canRetry = request.body().length == 0
                    && (request.method().equals(HttpMethod.GET) || request.method().equals(HttpMethod.HEAD));
            return next(candidates(route), 0, request, canRetry ? 2 : 1, null);
        }).onErrorResume(Failed.class, failure -> failure.reply == null
                ? Mono.error(failure) : Mono.just(failure.reply));
    }

    private List<Upstream> candidates(Route route) {
        var key = new PoolKey(route.id(), route.upstreams());
        List<Upstream> candidates = rotations.get(key, pool -> new RoundRobin<>(
                pool.nodes().stream().map(upstreams::get).toList())).candidates();
        if (route.balance() == Balance.ROUND_ROBIN) {
            return candidates;
        }
        return candidates.stream().map(node -> new Load(node, node.inFlight().get()))
                .sorted(Comparator.comparingInt(Load::inFlight)).map(Load::upstream).toList();
    }

    private Mono<Reply> next(List<Upstream> nodes, int index, Request request, int attempts, Failed lastFailure) {
        if (index == nodes.size()) {
            return Mono.error(lastFailure == null ? new Failed(503, "upstreams_unavailable", false, null) : lastFailure);
        }
        Upstream node = nodes.get(index);
        return Mono.defer(() -> {
                    node.inFlight().incrementAndGet();
                    return Mono.defer(() -> exchange(node, request)).timeout(limits.attemptTimeout())
                            .doFinally(ignored -> node.inFlight().decrementAndGet());
                })
                .onErrorMap(error -> !(error instanceof Failed), ProxyClient::transportFailure)
                .transformDeferred(CircuitBreakerOperator.of(node.breaker()))
                .doOnSuccess(ignored -> metrics.attempt(node.name(), "response"))
                .doOnError(Failed.class, failure -> metrics.attempt(node.name(), failure.code))
                .doOnCancel(() -> metrics.attempt(node.name(), "cancelled"))
                .onErrorResume(Failed.class, failure -> {
                    if (attempts > 1 && failure.retryable && index + 1 < nodes.size()) {
                        return next(nodes, index + 1, request, attempts - 1, failure);
                    }
                    return Mono.error(failure);
                })
                .onErrorResume(CallNotPermittedException.class, ignored -> {
                    metrics.attempt(node.name(), "circuit_open");
                    return next(nodes, index + 1, request, attempts, lastFailure);
                });
    }

    private Mono<Reply> exchange(Upstream node, Request request) {
        var outgoing = client.method(request.method()).uri(request.target().at(node.origin()))
                .headers(headers -> headers.addAll(request.headers()));
        if (request.body().length > 0) {
            outgoing.contentLength(request.body().length)
                    .body(BodyInserters.fromDataBuffers(Mono.just(DefaultDataBufferFactory.sharedInstance.wrap(request.body()))));
        }
        return outgoing.exchangeToMono(response -> {
            var status = response.statusCode();
            if (status.is1xxInformational()) {
                return Mono.error(new Failed(502, "unsupported_upstream_response", false, null));
            }
            boolean preserveLength = request.method().equals(HttpMethod.HEAD) || status.value() == 304;
            HttpHeaders headers = ProxyHeaders.response(response.headers().asHttpHeaders(), preserveLength);
            return response.bodyToMono(byte[].class).defaultIfEmpty(EMPTY).flatMap(body -> {
                HttpHeaders originHeaders = response.headers().asHttpHeaders();
                int ttl = headers.getOrEmpty(HttpHeaders.VARY).equals(originHeaders.getOrEmpty(HttpHeaders.VARY))
                        && headers.getOrEmpty(HttpHeaders.CACHE_CONTROL).equals(originHeaders.getOrEmpty(HttpHeaders.CACHE_CONTROL))
                        ? ResponseCache.originTtl(originHeaders) : 0;
                var reply = new Reply(status, headers, body, ttl);
                if (status.is5xxServerError()) {
                    boolean retryable = status.value() == 502 || status.value() == 503 || status.value() == 504;
                    return Mono.error(new Failed(status.value(), "upstream_5xx", retryable, reply));
                }
                return Mono.just(reply);
            });
        });
    }

    private static Failed transportFailure(Throwable cause) {
        for (Throwable current = cause; current != null; current = current.getCause()) {
            if (current instanceof TimeoutException || current instanceof ReadTimeoutException
                    || current instanceof ConnectTimeoutException) {
                return new Failed(504, "upstream_timeout", true, null);
            }
            if (current instanceof org.springframework.core.io.buffer.DataBufferLimitException) {
                return new Failed(502, "upstream_body_too_large", false, null);
            }
        }
        return new Failed(502, "upstream_transport", true, null);
    }

    record Request(HttpMethod method, RequestTarget target, HttpHeaders headers, byte[] body) {}

    record Reply(HttpStatusCode status, HttpHeaders headers, byte[] body, int originTtl) {}

    private record PoolKey(String route, List<String> nodes) {}

    private record Load(Upstream upstream, int inFlight) {}

    static final class Failed extends RuntimeException {

        final int status;
        final String code;
        final boolean retryable;
        final Reply reply;

        Failed(int status, String code, boolean retryable, Reply reply) {
            super(code);
            this.status = status;
            this.code = code;
            this.retryable = retryable;
            this.reply = reply;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class PoolConfiguration {

        @Bean(destroyMethod = "dispose")
        ConnectionProvider upstreamConnections(GatewayConfig config) {
            var limits = config.limits();
            return ConnectionProvider.builder("gateflow-upstream")
                    .maxConnections(limits.maxInFlight())
                    .pendingAcquireMaxCount(limits.maxInFlight())
                    .pendingAcquireTimeout(limits.attemptTimeout())
                    .build();
        }
    }
}
