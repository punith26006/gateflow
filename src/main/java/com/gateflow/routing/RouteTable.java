package com.gateflow.routing;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Route;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class RouteTable {

    private final AtomicReference<Snapshot> active;

    public RouteTable(GatewayConfig config) {
        this(config, false);
    }

    @Autowired
    public RouteTable(GatewayConfig config, @Value("${gateflow.control.enabled:false}") boolean persistent) {
        active = new AtomicReference<>(persistent ? new Snapshot(-1, List.of()) : snapshot(0, config.routes()));
    }

    public Snapshot current() {
        return active.get();
    }

    public void install(long revision, List<Route> routes) {
        Snapshot proposal = snapshot(revision, routes);
        active.getAndUpdate(previous -> revision > previous.revision() ? proposal : previous);
    }

    public Route match(String path) {
        return current().match(path);
    }

    private static Snapshot snapshot(long revision, List<Route> routes) {
        return new Snapshot(revision, routes.stream()
                .sorted(Comparator.comparingInt((Route route) -> route.prefix().length()).reversed())
                .toList());
    }

    public record Snapshot(long revision, List<Route> routes) {

        public boolean ready() {
            return revision >= 0;
        }

        public Route match(String path) {
            for (Route route : routes) {
                String prefix = route.prefix();
                if (path.startsWith(prefix) && (path.length() == prefix.length() || path.charAt(prefix.length()) == '/')) {
                    return route;
                }
            }
            return null;
        }
    }
}
