package com.gateflow.proxy;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.gateflow.config.GatewayConfig.Route;
import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Balance;
import com.gateflow.routing.RequestTarget;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerResponse;
import reactor.netty.resources.ConnectionProvider;
import reactor.test.StepVerifier;

import static com.gateflow.TestConfig.publicConfig;
import static com.gateflow.TestConfig.route;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ProxyClientTest {

    private final AtomicInteger firstStatus = new AtomicInteger(200);
    private final AtomicInteger secondStatus = new AtomicInteger(200);
    private final AtomicInteger firstCalls = new AtomicInteger();
    private final AtomicInteger secondCalls = new AtomicInteger();
    private final AtomicInteger thirdCalls = new AtomicInteger();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ConnectionProvider pool = ConnectionProvider.create("proxy-test", 4);
    private DisposableServer first;
    private DisposableServer second;
    private DisposableServer third;

    @BeforeEach
    void startUpstreams() {
        first = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> {
            firstCalls.incrementAndGet();
            if (request.uri().endsWith("/slow")) {
                return Mono.delay(Duration.ofSeconds(8)).then(Mono.defer(() -> output(response, 200, "first")));
            }
            if (request.uri().endsWith("/dropped")) {
                return request.receive().then(Mono.fromRunnable(() ->
                        response.withConnection(connection -> connection.channel().close())));
            }
            return request.receive().then(Mono.defer(() -> output(response, firstStatus.get(), "first")));
        }).bindNow();
        second = server(secondStatus, "second", secondCalls);
        third = server(new AtomicInteger(502), "third", thirdCalls);
    }

    @AfterEach
    void close() {
        pool.disposeLater().block(Duration.ofSeconds(5));
        first.disposeNow();
        second.disposeNow();
        third.disposeNow();
        registry.close();
    }

    @Test
    void getAndHeadFailOverButPostIsSentOnlyOnce() {
        firstStatus.set(503);
        Route route = route("orders", "/api/orders", List.of("first", "second"));
        assertThat(forward(client(route), route, HttpMethod.GET, "/api/orders", new byte[0]).headers()
                .getFirst("X-Upstream")).isEqualTo("second");
        assertThat(forward(client(route), route, HttpMethod.HEAD, "/api/orders", new byte[0]).headers()
                .getFirst("X-Upstream")).isEqualTo("second");
        assertThat(forward(client(route), route, HttpMethod.POST, "/api/orders", new byte[] {42}).status().value())
                .isEqualTo(503);
        assertThat(firstCalls.get()).isEqualTo(3);
        assertThat(secondCalls.get()).isEqualTo(2);
    }

    @Test
    void totalAttemptBudgetIsTwoEvenWithThreeCandidates() {
        firstStatus.set(502);
        Route route = route("orders", "/api/orders", List.of("first", "third", "second"));
        var reply = forward(client(route), route, HttpMethod.GET, "/api/orders", new byte[0]);
        assertThat(reply.status().value()).isEqualTo(502);
        assertThat(firstCalls.get()).isEqualTo(1);
        assertThat(thirdCalls.get()).isEqualTo(1);
        assertThat(secondCalls.get()).isZero();
    }

    @Test
    void timeoutsAreBoundedAndMutationIsNotRetried() {
        Route route = route("orders", "/api/orders", List.of("first", "second"));
        Route warmup = route("warmup", "/warmup", List.of("first"));
        ProxyClient client = client(route, warmup);
        assertThat(forward(client, warmup, HttpMethod.GET, "/warmup", new byte[0]).status().value()).isEqualTo(200);
        int callsBeforeTimeout = firstCalls.get();
        long start = System.nanoTime();
        StepVerifier.create(client.forward(route, request(HttpMethod.POST, "/api/orders/slow", new byte[] {2})))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ProxyClient.Failed.class,
                        failure -> assertThat(failure.status).isEqualTo(504)))
                .verify(Duration.ofSeconds(5));
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(3));
        assertThat(firstCalls.get()).isEqualTo(callsBeforeTimeout + 1);
        assertThat(secondCalls.get()).isZero();
    }

    @Test
    void transportCloseAfterMutationBodyDoesNotTriggerAnImplicitRetry() {
        Route route = route("orders", "/api/orders", List.of("first", "second"));
        Route warmup = route("warmup", "/warmup", List.of("first"));
        ProxyClient client = client(route, warmup);
        assertThat(forward(client, warmup, HttpMethod.GET, "/warmup", new byte[0]).status().value()).isEqualTo(200);
        int callsBeforeClose = firstCalls.get();
        StepVerifier.create(client.forward(route, request(HttpMethod.POST, "/api/orders/dropped", new byte[] {2})))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ProxyClient.Failed.class,
                        failure -> assertThat(failure.status).isEqualTo(502)))
                .verify(Duration.ofSeconds(3));
        assertThat(firstCalls.get()).isEqualTo(callsBeforeClose + 1);
        assertThat(secondCalls.get()).isZero();
    }

    @Test
    void breakerOpensRejectsThenClosesAfterHealthyProbe() throws InterruptedException {
        firstStatus.set(502);
        Route route = route("orders", "/api/orders", List.of("first"));
        ProxyClient client = client(route);
        for (int i = 0; i < 4; i++) {
            assertThat(forward(client, route, HttpMethod.GET, "/api/orders", new byte[0]).status().value())
                    .isEqualTo(502);
        }
        StepVerifier.create(client.forward(route, request(HttpMethod.GET, "/api/orders", new byte[0])))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ProxyClient.Failed.class,
                        failure -> assertThat(failure.status).isEqualTo(503)))
                .verify(Duration.ofSeconds(2));
        assertThat(firstCalls.get()).isEqualTo(4);
        firstStatus.set(200);
        Thread.sleep(2200);
        assertThat(forward(client, route, HttpMethod.GET, "/api/orders", new byte[0]).status().value()).isEqualTo(200);
        assertThat(registry.get("gateflow.breaker.transition").tags("upstream", "first", "state", "CLOSED")
                .counter().count()).isEqualTo(1);
    }

    @Test
    void skippingOpenCircuitDoesNotRetryConsumedAttempts() {
        firstStatus.set(502);
        secondStatus.set(502);
        Route single = route("single", "/single", List.of("first"));
        Route three = route("orders", "/api/orders", List.of("first", "third", "second"));
        ProxyClient client = client(single, three);
        for (int i = 0; i < 4; i++) {
            forward(client, single, HttpMethod.GET, "/single", new byte[0]);
        }
        assertThat(forward(client, three, HttpMethod.GET, "/api/orders", new byte[0]).headers()
                .getFirst("X-Upstream")).isEqualTo("second");
        assertThat(firstCalls.get()).isEqualTo(4);
        assertThat(thirdCalls.get()).isEqualTo(1);
        assertThat(secondCalls.get()).isEqualTo(1);
    }

    @Test
    void leastConnectionsSkipsBusyUpstreamAndCancellationClearsItsLoad() {
        Route base = route("orders", "/api/orders", List.of("first", "second"));
        Route least = new Route(base.id(), base.prefix(), base.auth(), base.methods(), base.upstreams(),
                base.quota(), Balance.LEAST_CONNECTIONS, 0);
        Route warmup = route("warmup", "/warmup", List.of("first"));
        ProxyClient client = client(Duration.ofMillis(1500), least, warmup);
        forward(client, warmup, HttpMethod.GET, "/warmup", new byte[0]);
        var load = registry.get("gateflow.upstream.inflight").tag("upstream", "first").gauge();
        var pending = client.forward(least, request(HttpMethod.GET, "/api/orders/slow", new byte[0]))
                .subscribe(ignored -> {}, ignored -> {});
        try {
            await().pollInterval(Duration.ofMillis(10)).atMost(Duration.ofSeconds(1))
                    .until(() -> firstCalls.get() == 2 && load.value() == 1);
            for (int i = 0; i < 2; i++) {
                assertThat(forward(client, least, HttpMethod.GET, "/api/orders", new byte[0]).headers()
                        .getFirst("X-Upstream")).isEqualTo("second");
            }
        } finally {
            pending.dispose();
        }
        await().atMost(Duration.ofSeconds(1)).until(() -> load.value() == 0);
    }

    private ProxyClient client(Route... routes) {
        return client(Duration.ofMillis(1500), routes);
    }

    private ProxyClient client(Duration timeout, Route... routes) {
        registry.clear();
        var config = publicConfig(Map.of("first", origin(first), "second", origin(second), "third", origin(third)),
                List.of(routes));
        var limits = config.limits();
        config = new GatewayConfig(config.upstreams(), config.routes(), config.auth(),
                new GatewayConfig.Limits(limits.requestBytes(), limits.responseBytes(), limits.maxInFlight(),
                        limits.requestTimeout(), timeout, Duration.ofSeconds(1), limits.redisTimeout()),
                config.quotaNamespace());
        return new ProxyClient(config, pool, new GatewayMetrics(registry));
    }

    private static ProxyClient.Reply forward(ProxyClient client, Route route, HttpMethod method, String target, byte[] body) {
        return client.forward(route, request(method, target, body)).block(Duration.ofSeconds(3));
    }

    private static ProxyClient.Request request(HttpMethod method, String target, byte[] body) {
        return new ProxyClient.Request(method, RequestTarget.from(URI.create(target)), new HttpHeaders(), body);
    }

    private static URI origin(DisposableServer server) {
        return URI.create("http://127.0.0.1:" + server.port());
    }

    private static DisposableServer server(AtomicInteger status, String name, AtomicInteger calls) {
        return HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> {
            calls.incrementAndGet();
            return request.receive().then(Mono.defer(() -> output(response, status.get(), name)));
        }).bindNow();
    }

    private static Mono<Void> output(HttpServerResponse response, int status, String name) {
        return response.status(status).header("X-Upstream", name).sendString(Mono.just(name)).then();
    }
}
