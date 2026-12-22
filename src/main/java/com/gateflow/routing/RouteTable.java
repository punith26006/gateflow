package com.gateflow.routing;

import java.util.Comparator;
import java.util.List;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.stereotype.Component;

@Component
public final class RouteTable {

    private final List<Route> longestFirst;

    public RouteTable(GatewayConfig config) {
        longestFirst = config.routes().stream()
                .sorted(Comparator.comparingInt((Route route) -> route.prefix().length()).reversed())
                .toList();
    }

    public Route match(String path) {
        for (Route route : longestFirst) {
            String prefix = route.prefix();
            if (path.startsWith(prefix) && (path.length() == prefix.length() || path.charAt(prefix.length()) == '/')) {
                return route;
            }
        }
        return null;
    }
}
