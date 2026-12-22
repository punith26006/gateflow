package com.gateflow.control;

import java.util.List;
import java.util.stream.Collectors;

import com.gateflow.config.GatewayConfig.AuthMode;
import com.gateflow.config.GatewayConfig.Balance;
import com.gateflow.config.GatewayConfig.Quota;
import com.gateflow.config.GatewayConfig.QuotaAlgorithm;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.http.HttpMethod;

record ManagedRoute(String id, String prefix, AuthMode auth, List<String> methods, List<String> upstreams,
                    int capacity, int refillPerSecond, Boolean enabled, Balance balance, int cacheSeconds,
                    QuotaAlgorithm algorithm, int windowSeconds) {

    ManagedRoute {
        if (enabled == null || methods == null || upstreams == null
                || methods.stream().anyMatch(method -> method == null || method.isBlank())
                || upstreams.stream().anyMatch(node -> node == null || node.isBlank())) {
            throw new IllegalArgumentException("Enabled, methods, and upstreams are required");
        }
        methods = List.copyOf(methods);
        upstreams = List.copyOf(upstreams);
        balance = balance == null ? Balance.ROUND_ROBIN : balance;
        algorithm = algorithm == null ? QuotaAlgorithm.TOKEN_BUCKET : algorithm;
    }

    Route toRoute() {
        var httpMethods = methods.stream().map(HttpMethod::valueOf).collect(Collectors.toUnmodifiableSet());
        return new Route(id, prefix, auth, httpMethods, upstreams,
                new Quota(capacity, refillPerSecond, algorithm, windowSeconds), balance, cacheSeconds);
    }

    static ManagedRoute from(Route route) {
        return new ManagedRoute(route.id(), route.prefix(), route.auth(),
                route.methods().stream().map(HttpMethod::name).sorted().toList(), route.upstreams(),
                route.quota().capacity(), route.quota().refillPerSecond(), true, route.balance(),
                route.cacheSeconds(), route.quota().algorithm(), route.quota().windowSeconds());
    }
}
