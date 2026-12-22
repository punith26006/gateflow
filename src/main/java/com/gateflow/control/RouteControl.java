package com.gateflow.control;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Route;
import com.gateflow.control.RouteStore.Revision;
import com.gateflow.routing.RouteTable;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.ReactiveHealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@Profile("control")
final class RouteControl {

    private final GatewayConfig config;
    private final RouteStore store;
    private final RouteTable table;
    private final List<ManagedRoute> defaults;
    private volatile boolean sourceHealthy;
    private Disposable refreshLoop;

    RouteControl(GatewayConfig config, RouteStore store, RouteTable table, MeterRegistry metrics) {
        this.config = config;
        this.store = store;
        this.table = table;
        this.defaults = config.routes().stream().map(ManagedRoute::from).toList();
        Gauge.builder("gateflow.route.config.revision", table, routes -> routes.current().revision()).register(metrics);
    }

    @PostConstruct
    void start() {
        refreshLoop = Flux.interval(Duration.ZERO, Duration.ofMillis(500))
                .onBackpressureDrop().concatMap(ignored -> refresh(), 0).subscribe();
    }

    @PreDestroy
    void stop() {
        refreshLoop.dispose();
    }

    private Mono<Void> refresh() {
        long revision = table.current().revision();
        Mono<Revision> updated = store.read(revision);
        if (revision < 0) {
            updated = updated.switchIfEmpty(Mono.defer(() -> store.seed(defaults).then(store.read(-1))));
        }
        return updated.doOnNext(next -> table.install(next.revision(), validate(next.routes())))
                .then(Mono.<Void>fromRunnable(() -> sourceHealthy = true))
                .onErrorResume(ignored -> {
                    sourceHealthy = false;
                    return Mono.empty();
                });
    }

    Mono<Revision> list() {
        return store.read(-1).switchIfEmpty(Mono.error(new Rejected(503, "control_config_unavailable")));
    }

    State state() {
        return new State(table.current().revision(), sourceHealthy,
                config.upstreams().keySet().stream().sorted().toList());
    }

    Mono<Revision> create(long expected, ManagedRoute route) {
        return change(expected, previous -> {
            if (previous.stream().anyMatch(existing -> existing.id().equals(route.id()))) {
                throw new Rejected(409, "route_id_exists");
            }
            var result = new ArrayList<>(previous);
            result.add(route);
            return result;
        });
    }

    Mono<Revision> replace(long expected, String id, ManagedRoute replacement) {
        if (!id.equals(replacement.id())) {
            return Mono.error(new Rejected(400, "route_id_mismatch"));
        }
        return change(expected, previous -> {
            var routes = new ArrayList<>(previous);
            routes.set(indexOf(routes, id), replacement);
            return routes;
        });
    }

    Mono<Revision> delete(long expected, String id) {
        return change(expected, previous -> {
            var routes = new ArrayList<>(previous);
            routes.remove(indexOf(routes, id));
            return routes;
        });
    }

    private Mono<Revision> change(long expected, UnaryOperator<List<ManagedRoute>> update) {
        return list().flatMap(previous -> {
            if (previous.revision() != expected) {
                return Mono.error(new Rejected(412, "revision_conflict"));
            }
            List<ManagedRoute> proposal = update.apply(previous.routes()).stream()
                    .sorted(Comparator.comparing(ManagedRoute::id, Comparator.nullsFirst(Comparator.naturalOrder())))
                    .toList();
            List<Route> active = validate(proposal);
            return store.replace(expected, proposal)
                    .switchIfEmpty(Mono.error(new Rejected(412, "revision_conflict")))
                    .doOnNext(committed -> table.install(committed.revision(), active));
        });
    }

    private List<Route> validate(List<ManagedRoute> configs) {
        List<Route> routes = configs.stream().map(ManagedRoute::toRoute).toList();
        config.validateManagedRoutes(routes);
        return java.util.stream.IntStream.range(0, routes.size())
                .filter(index -> configs.get(index).enabled()).mapToObj(routes::get).toList();
    }

    private static int indexOf(List<ManagedRoute> routes, String id) {
        for (int i = 0; i < routes.size(); i++) {
            if (id.equals(routes.get(i).id())) {
                return i;
            }
        }
        throw new Rejected(404, "route_not_found");
    }

    record State(long activeRevision, boolean sourceHealthy, List<String> upstreams) {}

    static final class Rejected extends RuntimeException {
        final int status;
        final String code;

        Rejected(int status, String code) {
            this.status = status;
            this.code = code;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("control")
    static class HealthConfig {
        @Bean
        ReactiveHealthIndicator routeSnapshot(RouteTable table) {
            return () -> Mono.fromSupplier(() -> table.current().ready() ? Health.up().build() : Health.down().build());
        }
    }
}
