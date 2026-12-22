package com.gateflow.routing;

import java.util.Map;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Balance;
import com.gateflow.config.GatewayConfig.QuotaAlgorithm;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;

class GatewayConfigBindingTest {

    @Test
    void bindsExistingYamlShapeWithDefaultsForAdvancedPolicies() {
        var properties = new MapConfigurationPropertySource(Map.ofEntries(
                entry("gateflow.upstreams.one", "http://127.0.0.1:8000"),
                entry("gateflow.routes[0].id", "test"),
                entry("gateflow.routes[0].prefix", "/test"),
                entry("gateflow.routes[0].auth", "PUBLIC"),
                entry("gateflow.routes[0].methods[0]", "GET"),
                entry("gateflow.routes[0].upstreams[0]", "one"),
                entry("gateflow.routes[0].quota.capacity", "10"),
                entry("gateflow.routes[0].quota.refill-per-second", "2"),
                entry("gateflow.auth.jwt.audience", "test"),
                entry("gateflow.quota-namespace", "test"),
                entry("gateflow.limits.request-bytes", "1024"),
                entry("gateflow.limits.response-bytes", "2048"),
                entry("gateflow.limits.max-in-flight", "4"),
                entry("gateflow.limits.request-timeout", "3s"),
                entry("gateflow.limits.attempt-timeout", "1s"),
                entry("gateflow.limits.connect-timeout", "300ms"),
                entry("gateflow.limits.redis-timeout", "300ms")
        ));
        var config = new Binder(properties).bind("gateflow", Bindable.of(GatewayConfig.class)).get();
        var route = config.routes().getFirst();
        assertThat(route.balance()).isEqualTo(Balance.ROUND_ROBIN);
        assertThat(route.quota().algorithm()).isEqualTo(QuotaAlgorithm.TOKEN_BUCKET);
        assertThat(route.cacheSeconds()).isZero();
    }
}
