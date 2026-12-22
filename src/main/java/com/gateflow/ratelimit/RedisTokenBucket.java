package com.gateflow.ratelimit;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.QuotaAlgorithm;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public final class RedisTokenBucket implements QuotaLimiter {

    private static final RedisScript<Long> BUCKET = RedisScript.of(new ClassPathResource("lua/token-bucket.lua"), Long.class);
    private static final RedisScript<Long> WINDOW = RedisScript.of(new ClassPathResource("lua/sliding-window.lua"), Long.class);
    private final ReactiveStringRedisTemplate redis;
    private final Duration timeout;
    private final String prefix;

    public RedisTokenBucket(ReactiveStringRedisTemplate redis, GatewayConfig config) {
        this.redis = redis;
        this.timeout = config.limits().redisTimeout();
        this.prefix = "gateflow:" + config.quotaNamespace() + ":quota:v2:";
    }

    @Override
    public Mono<Decision> acquire(Route route, String identity) {
        String encodedIdentity = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identity.getBytes(StandardCharsets.UTF_8));
        var quota = route.quota();
        boolean sliding = quota.algorithm() == QuotaAlgorithm.SLIDING_WINDOW;
        int rateOrWindow = sliding ? quota.windowSeconds() : quota.refillPerSecond();
        String key = prefix + route.id() + ":" + quota.algorithm() + ":" + quota.capacity() + ":"
                + rateOrWindow + ":" + encodedIdentity;
        List<String> arguments = sliding
                ? List.of(Integer.toString(quota.capacity()), Integer.toString(rateOrWindow * 1000), UUID.randomUUID().toString())
                : List.of(Integer.toString(quota.capacity()), Integer.toString(rateOrWindow));
        return redis.execute(sliding ? WINDOW : BUCKET, List.of(key), arguments)
                .single()
                .timeout(timeout)
                .map(Decision::new)
                .onErrorMap(ignored -> new Unavailable());
    }
}
