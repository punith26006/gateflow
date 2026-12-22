package com.gateflow.resilience;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

public record Upstream(String name, URI origin, CircuitBreaker breaker, AtomicInteger inFlight) {

    private static final CircuitBreakerConfig BREAKER_CONFIG = CircuitBreakerConfig.custom()
            .slidingWindowSize(4)
            .minimumNumberOfCalls(4)
            .failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(2))
            .permittedNumberOfCallsInHalfOpenState(1)
            .build();

    public Upstream(String name, URI origin) {
        this(name, origin, CircuitBreaker.of(name, BREAKER_CONFIG), new AtomicInteger());
    }
}
