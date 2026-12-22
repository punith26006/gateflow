package com.gateflow.proxy;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import com.gateflow.config.GatewayConfig;
import com.gateflow.routing.RequestTarget;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.netty.channel.ChannelOption;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.netty.http.client.HttpClient;

@Component
final class UpstreamHealth {

    private static final Duration DEADLINE = Duration.ofSeconds(1);
    private final GatewayConfig config;
    private final MeterRegistry metrics;
    private final RequestTarget target;
    private final HttpClient client = HttpClient.newConnection().disableRetry(true).followRedirect(false)
            .resolver(resolver -> resolver.cacheMaxTimeToLive(Duration.ofSeconds(5)).cacheNegativeTimeToLive(Duration.ZERO))
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 450).responseTimeout(DEADLINE);
    private Disposable checks;

    UpstreamHealth(GatewayConfig config, MeterRegistry metrics,
                   @Value("${gateflow.upstream-probe.path:}") String path) {
        this.config = config;
        this.metrics = metrics;
        this.target = path.isBlank() ? null : probeTarget(path);
    }

    @PostConstruct
    void start() {
        if (target == null) {
            return;
        }
        var endpoints = config.upstreams().entrySet().stream().map(entry -> {
            var endpoint = new Endpoint(target.at(entry.getValue()), new AtomicInteger(-1));
            Gauge.builder("gateflow.upstream.probe", endpoint.state(), AtomicInteger::get)
                    .tag("upstream", entry.getKey()).strongReference(true)
                    .description("Last direct HTTP probe, -1 unknown, 0 unavailable, 1 responding")
                    .register(metrics);
            return endpoint;
        }).toList();
        checks = Flux.interval(Duration.ZERO, Duration.ofSeconds(3)).onBackpressureDrop()
                .concatMap(ignored -> Flux.fromIterable(endpoints).flatMap(endpoint ->
                        client.head().uri(endpoint.uri().toString()).response()
                                .map(response -> response.status().code() / 100 == 2 ? 1 : 0)
                                .timeout(DEADLINE).onErrorReturn(0).defaultIfEmpty(0)
                                .doOnNext(endpoint.state()::set), 4).then(), 0)
                .subscribe();
    }

    @PreDestroy
    void stop() {
        if (checks != null) {
            checks.dispose();
        }
    }

    private static RequestTarget probeTarget(String path) {
        RequestTarget target = RequestTarget.from(URI.create(path));
        if (!path.equals(target.rawPath())) {
            throw new IllegalArgumentException("Upstream probe must use an absolute path");
        }
        return target;
    }

    private record Endpoint(URI uri, AtomicInteger state) {}
}
