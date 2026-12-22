package com.gateflow.proxy;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.gateflow.config.GatewayConfig.Route;
import com.gateflow.routing.RequestTarget;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
final class ResponseCache {

    private static final Set<String> SUPPORTED_VARY = Set.of("accept", "accept-language", "accept-encoding");
    private static final List<String> BYPASS = List.of("Authorization", "Cookie", "X-API-Key", "Cache-Control",
            "Pragma", "Range", "If-Range", "If-Match", "If-None-Match", "If-Modified-Since", "If-Unmodified-Since");
    private final Cache<Key, Entry> entries = Caffeine.newBuilder().maximumWeight(16_777_216)
            .weigher((Key key, Entry entry) -> entry.reply().body().length + 32_768)
            .expireAfterWrite(Duration.ofSeconds(60)).build();
    private final ProxyClient proxy;
    private final MeterRegistry metrics;

    ResponseCache(ProxyClient proxy, MeterRegistry metrics) {
        this.proxy = proxy;
        this.metrics = metrics;
    }

    Mono<Forwarded> forward(long revision, Route route, ProxyClient.Request request, HttpHeaders incoming) {
        if (route.cacheSeconds() == 0 || !request.method().equals(HttpMethod.GET) || request.body().length > 0
                || BYPASS.stream().anyMatch(incoming::containsHeader)) {
            return proxy.forward(route, request).map(reply -> new Forwarded(reply, null, 0));
        }
        var key = key(revision, route, request);
        Entry entry = entries.getIfPresent(key);
        long now = System.nanoTime();
        if (entry != null && now - entry.created() < entry.ttl()) {
            record(route.id(), "hit");
            return Mono.just(new Forwarded(entry.reply(), "HIT", TimeUnit.NANOSECONDS.toSeconds(now - entry.created())));
        }
        record(route.id(), "miss");
        return proxy.forward(route, request).map(reply -> {
            if (reply.status().value() == 200 && reply.originTtl() > 0) {
                long ttl = TimeUnit.SECONDS.toNanos(Math.min(route.cacheSeconds(), reply.originTtl()));
                entries.put(key, new Entry(reply, System.nanoTime(), ttl));
            }
            return new Forwarded(reply, "MISS", 0);
        });
    }

    static Key key(long revision, Route route, ProxyClient.Request request) {
        HttpHeaders forwarded = request.headers();
        return new Key(revision, route, request.target(), List.copyOf(forwarded.getOrEmpty("Accept")),
                List.copyOf(forwarded.getOrEmpty("Accept-Language")), List.copyOf(forwarded.getOrEmpty("Accept-Encoding")));
    }

    static int originTtl(HttpHeaders headers) {
        if (headers.containsHeader("Set-Cookie") || headers.containsHeader("Age")
                || headers.containsHeader("Pragma") || headers.getOrEmpty("Vary").stream()
                .flatMap(line -> Arrays.stream(line.split(",")))
                .map(String::trim).map(token -> token.toLowerCase(Locale.ROOT))
                .anyMatch(token -> !SUPPORTED_VARY.contains(token))) {
            return 0;
        }
        int ttl = 0;
        boolean explicitPublic = false;
        for (String line : headers.getOrEmpty("Cache-Control")) {
            for (String directive : line.split(",")) {
                String value = directive.trim().toLowerCase(Locale.ROOT);
                if (value.equals("public")) {
                    explicitPublic = true;
                } else if (value.matches("max-age=[0-9]{1,9}")) {
                    int seconds = Integer.parseInt(value.substring(8));
                    if (ttl != 0 || seconds == 0) {
                        return 0;
                    }
                    ttl = seconds;
                } else {
                    return 0;
                }
            }
        }
        return explicitPublic ? ttl : 0;
    }

    private void record(String route, String outcome) {
        metrics.counter("gateflow.cache", "route", route, "outcome", outcome).increment();
    }

    record Forwarded(ProxyClient.Reply reply, String cacheStatus, long ageSeconds) {}
    record Key(long revision, Route route, RequestTarget target, List<String> accept, List<String> language, List<String> encoding) {}
    private record Entry(ProxyClient.Reply reply, long created, long ttl) {}
}
