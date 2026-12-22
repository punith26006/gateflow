package com.gateflow.ratelimit;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public final class RedisTokenBucket implements QuotaLimiter {

    private static final RedisScript<Long> SCRIPT = RedisScript.of(new ClassPathResource("lua/token-bucket.lua"), Long.class);
    private final ReactiveStringRedisTemplate redis;
    private final Duration timeout;
    private final String prefix;

    public RedisTokenBucket(ReactiveStringRedisTemplate redis, GatewayConfig config) {
        this.redis = redis;
        this.timeout = config.limits().redisTimeout();
        this.prefix = "gateflow:" + config.quotaNamespace() + ":bucket:v1:";
    }

    @Override
    public Mono<Decision> acquire(Route route, String identity) {
        String encodedIdentity = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identity.getBytes(StandardCharsets.UTF_8));
        String key = prefix + route.id() + ":" + encodedIdentity;
        return redis.execute(SCRIPT, List.of(key), List.of(Integer.toString(route.quota().capacity()),
                        Integer.toString(route.quota().refillPerSecond())))
                .single()
                .timeout(timeout)
                .map(Decision::new)
                .onErrorMap(ignored -> new Unavailable());
    }
}
