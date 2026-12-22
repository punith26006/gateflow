package com.gateflow;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Auth;
import com.gateflow.config.GatewayConfig.AuthMode;
import com.gateflow.config.GatewayConfig.Jwt;
import com.gateflow.config.GatewayConfig.Limits;
import com.gateflow.config.GatewayConfig.Quota;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.http.HttpMethod;

public final class TestConfig {

    private TestConfig() {}

    public static GatewayConfig publicConfig(Map<String, URI> upstreams, List<Route> routes) {
        return new GatewayConfig(upstreams, routes, new Auth(Map.of(), new Jwt(null, null, null)),
                new Limits(1024, 4096, 8, Duration.ofSeconds(2), Duration.ofMillis(450),
                        Duration.ofMillis(350), Duration.ofMillis(300)), "unit");
    }

    public static Route route(String id, String prefix, List<String> upstreams) {
        return new Route(id, prefix, AuthMode.PUBLIC, Set.of(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.POST),
                upstreams, new Quota(12, 1));
    }
}
