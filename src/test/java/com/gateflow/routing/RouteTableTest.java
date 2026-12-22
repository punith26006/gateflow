package com.gateflow.routing;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.gateflow.config.GatewayConfig.Route;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.gateflow.TestConfig.publicConfig;
import static com.gateflow.TestConfig.route;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class RouteTableTest {

    private static final List<String> NODES = List.of("backend");
    private static final URI ORIGIN = URI.create("http://backend:8000");

    @Test
    void matchesLongestBoundaryAndSnapshotsConfiguration() {
        var routes = new ArrayList<>(List.of(route("root", "/api", NODES),
                route("orders", "/api/orders", NODES)));
        var table = new RouteTable(publicConfig(Map.of("backend", ORIGIN), routes));
        routes.clear();
        assertThat(table.match("/api/orders/42").id()).isEqualTo("orders");
        assertThat(table.match("/api/orders").id()).isEqualTo("orders");
        assertThat(table.match("/api/orders-old").id()).isEqualTo("root");
        assertThat(table.match("/apis")).isNull();
    }

    @Test
    void persistentReplicaStartsEmptyAndNeverRollsBackToAnOlderRevision() {
        var config = publicConfig(Map.of("backend", ORIGIN), List.of(route("root", "/api", NODES)));
        var table = new RouteTable(config, true);
        assertThat(table.current().ready()).isFalse();
        table.install(5, List.of(route("current", "/new", NODES)));
        var inFlight = table.current();
        table.install(4, List.of(route("stale", "/old", NODES)));
        assertThat(table.match("/old")).isNull();
        table.install(6, List.of());
        assertThat(table.current().ready()).isTrue();
        assertThat(table.current().revision()).isEqualTo(6);
        assertThat(table.match("/new")).isNull();
        assertThat(inFlight.match("/new").id()).isEqualTo("current");
    }

    @Test
    void preservesRawQueryAndUsesTheConfiguredOrigin() {
        var target = RequestTarget.from(URI.create("https://unrelated.invalid/api/%E2%82%AC?q=a%2Bb&x=&x=two+words"));
        assertThat(target.at(ORIGIN).toString()).isEqualTo("http://backend:8000/api/%E2%82%AC?q=a%2Bb&x=&x=two+words");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/../catalog", "/api/a%2Fb", "/api/%2e%2e", "/api/%5C",
            "/api/item;id=1", "/api/%252e", "/api/a//b", "/api/%01"})
    void rejectsAmbiguousPaths(String path) {
        assertThatIllegalArgumentException().isThrownBy(() -> RequestTarget.from(URI.create(path)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://backend:8000", "http://user@backend:8000", "http://backend:8000/",
            "http://backend:8000?a=b", "http://backend:8000#part", "http://backend", "http://backend:65536"})
    void rejectsNonOriginUpstreams(String origin) {
        var routes = List.of(route("orders", "/api/orders", NODES));
        assertThatIllegalArgumentException().isThrownBy(() -> publicConfig(Map.of("backend", URI.create(origin)), routes));
    }

    @Test
    void rejectsUnknownUpstreamsAndDuplicatePrefixes() {
        Map<String, URI> allowlist = Map.of("backend", ORIGIN);
        Route orders = route("orders", "/api/orders", NODES);
        assertThatIllegalArgumentException().isThrownBy(() ->
                publicConfig(allowlist, List.of(route("orders", "/api/orders", List.of("other")))));
        assertThatIllegalArgumentException().isThrownBy(() ->
                publicConfig(allowlist, List.of(orders, route("other", "/api/orders", NODES))));
    }
}
