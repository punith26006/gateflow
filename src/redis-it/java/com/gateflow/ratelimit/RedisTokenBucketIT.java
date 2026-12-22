package com.gateflow.ratelimit;

import java.net.URI;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Quota;
import com.gateflow.config.GatewayConfig.Route;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Flux;

import static com.gateflow.TestConfig.publicConfig;
import static com.gateflow.TestConfig.route;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
class RedisTokenBucketIT {

    private static final Duration WAIT = Duration.ofSeconds(5);

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(
            "redis:7.4-alpine@sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe"))
            .withExposedPorts(6379)
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIp("127.0.0.1"), ExposedPort.tcp(6379))));

    private final Route orders = route("orders", "/api/orders", List.of("backend"));
    private final GatewayConfig config = publicConfig(Map.of("backend", URI.create("http://127.0.0.1:8000")),
            List.of(orders));
    private LettuceConnectionFactory a;
    private LettuceConnectionFactory b;
    private ReactiveStringRedisTemplate store;
    private RedisTokenBucket first;
    private RedisTokenBucket second;

    @BeforeEach
    void connect() {
        a = connectToRedis();
        b = connectToRedis();
        store = new ReactiveStringRedisTemplate(a);
        first = new RedisTokenBucket(store, config);
        second = new RedisTokenBucket(new ReactiveStringRedisTemplate(b), config);
        first.acquire(orders, "warm-a").block(WAIT);
        second.acquire(orders, "warm-b").block(WAIT);
    }

    @AfterEach
    void disconnect() {
        a.destroy();
        b.destroy();
    }

    @Test
    void bothClientsDebitOneAtomicBucketAndOtherIdentitiesStayIndependent() {
        String identity = "concurrent-" + UUID.randomUUID();
        long start = System.nanoTime();
        var decisions = Flux.range(0, 48)
                .flatMap(i -> (i % 2 == 0 ? first : second).acquire(orders, identity), 48)
                .collectList().block(WAIT);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
        assertThat(decisions).hasSize(48).filteredOn(QuotaLimiter.Decision::allowed).hasSize(12);
        assertThat(decisions).filteredOn(decision -> !decision.allowed())
                .allSatisfy(decision -> assertThat(decision.retryAfterSeconds()).isEqualTo(1));
        assertThat(second.acquire(orders, identity + "-other").block(WAIT).allowed()).isTrue();
    }

    @Test
    void refillsAndExpiresBucketStateInRedis() {
        var small = new Route("small", orders.prefix(), orders.auth(), orders.methods(), orders.upstreams(),
                new Quota(1, 1));
        String identity = "ttl-" + UUID.randomUUID();
        String key = "gateflow:unit:quota:v2:small:TOKEN_BUCKET:1:1:"
                + Base64.getUrlEncoder().withoutPadding().encodeToString(identity.getBytes(UTF_8));
        assertThat(first.acquire(small, identity).block(WAIT).allowed()).isTrue();
        assertThat(second.acquire(small, identity).block(WAIT).allowed()).isFalse();
        assertThat(store.getExpire(key).block(WAIT)).isPositive().isLessThanOrEqualTo(Duration.ofSeconds(1));
        await().atMost(WAIT).until(() -> !Boolean.TRUE.equals(store.hasKey(key).block(WAIT)));
        assertThat(second.acquire(small, identity).block(WAIT).allowed()).isTrue();
    }

    private static LettuceConnectionFactory connectToRedis() {
        var connection = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        connection.afterPropertiesSet();
        return connection;
    }
}
