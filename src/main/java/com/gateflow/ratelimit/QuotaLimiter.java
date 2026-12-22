package com.gateflow.ratelimit;

import com.gateflow.config.GatewayConfig.Route;
import reactor.core.publisher.Mono;

public interface QuotaLimiter {

    Mono<Decision> acquire(Route route, String identity);

    record Decision(long retryAfterMillis) {
        public boolean allowed() {
            return retryAfterMillis == 0;
        }

        public long retryAfterSeconds() {
            return Math.ceilDiv(retryAfterMillis, 1000);
        }
    }

    final class Unavailable extends RuntimeException {
        public Unavailable() {
            super("Quota store unavailable");
        }
    }
}
