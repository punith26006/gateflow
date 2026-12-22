package com.gateflow.control;

import java.time.Duration;
import java.util.List;

import io.r2dbc.postgresql.codec.Json;
import org.springframework.context.annotation.Profile;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("control")
final class RouteStore {

    private static final TypeReference<List<ManagedRoute>> ROUTES = new TypeReference<>() {};
    private static final Duration TIMEOUT = Duration.ofSeconds(2);
    private final DatabaseClient db;
    private final ObjectMapper json;

    RouteStore(R2dbcEntityTemplate r2dbc, ObjectMapper json) {
        this.db = r2dbc.getDatabaseClient();
        this.json = json;
    }

    Mono<Revision> read(long newerThan) {
        return db.sql("SELECT revision, routes FROM route_config WHERE singleton AND revision > :revision")
                .bind("revision", newerThan)
                .map((row, metadata) -> new Revision(row.get("revision", Long.class),
                        json.readValue(row.get("routes", Json.class).asString(), ROUTES)))
                .one().timeout(TIMEOUT);
    }

    Mono<Void> seed(List<ManagedRoute> routes) {
        return db.sql("INSERT INTO route_config (singleton, revision, routes) VALUES (true, 0, :routes) "
                        + "ON CONFLICT (singleton) DO NOTHING")
                .bind("routes", encode(routes)).fetch().rowsUpdated().then().timeout(TIMEOUT);
    }

    Mono<Revision> replace(long expected, List<ManagedRoute> routes) {
        return db.sql("UPDATE route_config SET revision = revision + 1, routes = :routes "
                        + "WHERE singleton AND revision = :expected RETURNING revision")
                .bind("expected", expected).bind("routes", encode(routes))
                .map((row, metadata) -> new Revision(row.get("revision", Long.class), routes))
                .one().timeout(TIMEOUT);
    }

    private Json encode(List<ManagedRoute> routes) {
        return Json.of(json.writeValueAsString(routes));
    }

    record Revision(long revision, List<ManagedRoute> routes) {
        Revision {
            routes = List.copyOf(routes);
        }
    }
}
