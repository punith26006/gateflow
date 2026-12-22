package com.gateflow.control;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;

import com.gateflow.control.RouteControl.Rejected;
import com.gateflow.control.RouteStore.Revision;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.codec.DecodingException;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.server.HandlerFunction;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;

@Configuration(proxyBeanMethods = false)
@Profile("control")
class ControlApi {

    private static final Pattern ADMIN_TOKEN = Pattern.compile("[A-Za-z0-9_-]{32,128}");
    private static final Pattern REVISION = Pattern.compile("\"[0-9]{1,18}\"");
    private final RouteControl control;
    private final byte[] adminDigest;
    private final WebClient prometheus;

    ControlApi(RouteControl control, @Value("${gateflow.control.admin-digest}") String digest,
               @Value("${gateflow.control.prometheus-url}") String prometheusUrl) {
        if (!digest.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Control API requires a configured administrator token digest");
        }
        this.control = control;
        this.adminDigest = HexFormat.of().parseHex(digest);
        this.prometheus = WebClient.builder().baseUrl(prometheusUrl).build();
    }

    @Bean
    RouterFunction<ServerResponse> controlRoutes() {
        return RouterFunctions.route()
                .GET("/control/routes", request -> control.list().flatMap(revision -> reply(200, revision)))
                .POST("/control/routes", request -> {
                    long expected = expectedRevision(request);
                    return requiredBody(request).flatMap(route -> control.create(expected, route))
                            .flatMap(revision -> reply(201, revision));
                })
                .PUT("/control/routes/{id}", request -> {
                    long expected = expectedRevision(request);
                    return requiredBody(request).flatMap(route -> control.replace(expected, request.pathVariable("id"), route))
                            .flatMap(revision -> reply(200, revision));
                })
                .DELETE("/control/routes/{id}", request -> control.delete(expectedRevision(request), request.pathVariable("id"))
                        .flatMap(revision -> reply(200, revision)))
                .GET("/control/state", request -> response(200).bodyValue(control.state()))
                .GET("/control/metrics", this::metrics)
                .filter(this::authenticated)
                .build();
    }

    private Mono<ServerResponse> authenticated(ServerRequest request, HandlerFunction<ServerResponse> next) {
        var credentials = request.headers().header(HttpHeaders.AUTHORIZATION);
        if (credentials.size() != 1 || !valid(credentials.getFirst())) {
            return response(401).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").bodyValue(Map.of("error", "unauthorized"));
        }
        return Mono.defer(() -> next.handle(request)).timeout(Duration.ofSeconds(4))
                .onErrorResume(Rejected.class, failure -> error(failure.status, failure.code))
                .onErrorResume(failure -> failure instanceof DataBufferLimitException
                                || failure instanceof ResponseStatusException status && status.getStatusCode().value() == 413,
                        failure -> error(413, "request_body_too_large"))
                .onErrorResume(failure -> failure instanceof IllegalArgumentException || failure instanceof DecodingException
                                || failure instanceof ServerWebInputException,
                        failure -> error(400, "invalid_route"))
                .onErrorResume(failure -> error(503, "control_store_unavailable"));
    }

    private static Mono<ManagedRoute> requiredBody(ServerRequest request) {
        MediaType type = request.headers().contentType().orElse(null);
        if (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(type)) {
            return Mono.error(new Rejected(415, "json_required"));
        }
        return request.bodyToMono(ManagedRoute.class)
                .switchIfEmpty(Mono.error(new Rejected(400, "route_body_required")));
    }

    private static long expectedRevision(ServerRequest request) {
        var tags = request.headers().header(HttpHeaders.IF_MATCH);
        if (tags.size() != 1 || !REVISION.matcher(tags.getFirst()).matches()) {
            throw new Rejected(428, "if_match_revision_required");
        }
        String tag = tags.getFirst();
        return Long.parseLong(tag.substring(1, tag.length() - 1));
    }

    private boolean valid(String authorization) {
        if (!authorization.regionMatches(true, 0, "Bearer ", 0, 7) || authorization.length() > 135) {
            return false;
        }
        String token = authorization.substring(7);
        if (!ADMIN_TOKEN.matcher(token).matches()) {
            return false;
        }
        try {
            return MessageDigest.isEqual(adminDigest,
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private Mono<ServerResponse> metrics(ServerRequest request) {
        return Mono.zip(query("sum by (route) (gateflow_request_seconds_count)"),
                        query("gateflow_upstream_circuit_state"),
                        query("up{job=\"gateflow\"}"),
                        query("gateflow_route_config_revision"),
                        query("gateflow_upstream_probe"))
                .flatMap(results -> response(200).bodyValue(Map.of("requests", results.getT1(),
                        "circuits", results.getT2(), "replicas", results.getT3(), "revisions", results.getT4(),
                        "probes", results.getT5())))
                .onErrorResume(ignored -> error(503, "metrics_unavailable"));
    }

    private Mono<JsonNode> query(String expression) {
        return prometheus.get().uri(builder -> builder.path("/api/v1/query").queryParam("query", "{expression}")
                        .build(expression)).retrieve().bodyToMono(JsonNode.class)
                .map(json -> json.path("data").path("result"))
                .filter(JsonNode::isArray).switchIfEmpty(Mono.error(new IllegalStateException("Invalid metrics data")))
                .timeout(Duration.ofSeconds(2));
    }

    private static Mono<ServerResponse> reply(int status, Revision revision) {
        return response(status).eTag(Long.toString(revision.revision())).bodyValue(revision);
    }

    private static Mono<ServerResponse> error(int status, String code) {
        return response(status).bodyValue(Map.of("error", code));
    }

    private static ServerResponse.BodyBuilder response(int status) {
        return ServerResponse.status(status).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store");
    }
}
