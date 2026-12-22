package com.gateflow.config;

import java.net.URI;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.http.HttpMethod;

@ConfigurationProperties("gateflow")
public record GatewayConfig(
        Map<String, URI> upstreams,
        List<Route> routes,
        Auth auth,
        Limits limits,
        String quotaNamespace) {

    private static final Pattern LABEL = Pattern.compile("[a-z][a-z0-9-]{0,47}");
    private static final Pattern PREFIX = Pattern.compile("(?:/[a-zA-Z0-9_-]+)+");
    private static final Pattern HOST = Pattern.compile("[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*");
    private static final Set<HttpMethod> METHODS = Set.of(HttpMethod.GET, HttpMethod.HEAD,
            HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE, HttpMethod.OPTIONS);

    public GatewayConfig {
        require(upstreams != null && !upstreams.isEmpty() && upstreams.size() <= 32,
                "Configure between 1 and 32 upstreams");
        require(routes != null && !routes.isEmpty() && routes.size() <= 64,
                "Configure between 1 and 64 routes");
        require(auth != null && limits != null, "Configure authentication and limits");
        require(label(quotaNamespace), "Invalid quota namespace");
        upstreams.forEach((name, origin) -> {
            require(label(name) && validOrigin(origin), "Invalid upstream name or HTTP origin");
        });
        validateRoutes(routes, upstreams, auth);
        upstreams = Map.copyOf(upstreams);
        routes = List.copyOf(routes);
    }

    public void validateManagedRoutes(List<Route> routes) {
        validateRoutes(routes, upstreams, auth);
    }

    private static void validateRoutes(List<Route> routes, Map<String, URI> upstreams, Auth auth) {
        require(routes.size() <= 64, "At most 64 routes are supported");
        var ids = new HashSet<String>();
        var prefixes = new HashSet<String>();
        for (Route route : routes) {
            require(ids.add(route.id()) && prefixes.add(route.prefix()), "Duplicate route ID or prefix");
            require(upstreams.keySet().containsAll(route.upstreams()), "Route references an unknown upstream");
            require(route.upstreams().stream().map(upstreams::get).distinct().count() == route.upstreams().size(),
                    "A route must use distinct upstream origins");
            require(switch (route.auth()) {
                case PUBLIC -> true;
                case API_KEY -> !auth.apiKeyHashes().isEmpty();
                case JWT -> auth.jwt().configured();
                case EITHER -> !auth.apiKeyHashes().isEmpty() && auth.jwt().configured();
            }, "Protected route is missing authentication configuration");
        }
    }

    private static boolean validOrigin(URI origin) {
        if (origin == null || !Set.of("http", "https").contains(String.valueOf(origin.getScheme()))) {
            return false;
        }
        return origin.getHost() != null && HOST.matcher(origin.getHost()).matches()
                && origin.getRawUserInfo() == null && origin.getRawPath().isEmpty()
                && origin.getRawQuery() == null && origin.getRawFragment() == null
                && origin.getPort() > 0 && origin.getPort() <= 65535;
    }

    private static boolean label(String value) {
        return value != null && LABEL.matcher(value).matches();
    }

    private static boolean durationBetween(Duration duration, long minMillis, long maxMillis) {
        return duration != null && duration.compareTo(Duration.ofMillis(minMillis)) >= 0
                && duration.compareTo(Duration.ofMillis(maxMillis)) <= 0;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    public enum AuthMode { PUBLIC, API_KEY, JWT, EITHER }
    public enum Balance { ROUND_ROBIN, LEAST_CONNECTIONS }
    public enum QuotaAlgorithm { TOKEN_BUCKET, SLIDING_WINDOW }

    public record Route(
            String id,
            String prefix,
            AuthMode auth,
            Set<HttpMethod> methods,
            List<String> upstreams,
            Quota quota,
            @DefaultValue("ROUND_ROBIN") Balance balance,
            @DefaultValue("0") int cacheSeconds) {

        public Route(String id, String prefix, AuthMode auth, Set<HttpMethod> methods,
                     List<String> upstreams, Quota quota) {
            this(id, prefix, auth, methods, upstreams, quota, Balance.ROUND_ROBIN, 0);
        }

        @ConstructorBinding
        public Route {
            require(label(id), "Invalid route ID");
            require(prefix != null && prefix.length() <= 128 && PREFIX.matcher(prefix).matches()
                    && !prefix.matches("/(?:actuator|control)(?:/.*)?"), "Invalid route prefix");
            require(auth != null && quota != null, "Route requires explicit auth and quota settings");
            require(methods != null && !methods.isEmpty() && METHODS.containsAll(methods), "Invalid route methods");
            require(upstreams != null && !upstreams.isEmpty() && upstreams.size() <= 8
                    && new HashSet<>(upstreams).size() == upstreams.size(), "Invalid route upstream list");
            require(balance != null, "Route requires a balancing policy");
            require(cacheSeconds >= 0 && cacheSeconds <= 60
                    && (cacheSeconds == 0 || auth == AuthMode.PUBLIC && methods.contains(HttpMethod.GET)),
                    "Cache must be 0 to 60 seconds and requires a public GET route");
            methods = Set.copyOf(methods);
            upstreams = List.copyOf(upstreams);
        }
    }

    public record Quota(int capacity, int refillPerSecond,
                        @DefaultValue("TOKEN_BUCKET") QuotaAlgorithm algorithm,
                        @DefaultValue("0") int windowSeconds) {

        public Quota(int capacity, int refillPerSecond) {
            this(capacity, refillPerSecond, QuotaAlgorithm.TOKEN_BUCKET, 0);
        }

        @ConstructorBinding
        public Quota {
            require(algorithm != null, "Quota requires an algorithm");
            if (algorithm == QuotaAlgorithm.SLIDING_WINDOW) {
                require(capacity >= 1 && capacity <= 10_000 && windowSeconds >= 1 && windowSeconds <= 3600
                        && refillPerSecond == 0, "Sliding window needs capacity 1 to 10000, 1 to 3600 seconds and zero refill");
            } else {
                require(capacity >= 1 && capacity <= 1_000_000 && refillPerSecond >= 1
                        && refillPerSecond <= 100_000 && windowSeconds == 0, "Invalid token bucket capacity or refill");
            }
        }
    }

    public record Auth(Map<String, String> apiKeyHashes, Jwt jwt) {

        public Auth {
            apiKeyHashes = apiKeyHashes == null ? Map.of() : Map.copyOf(apiKeyHashes);
            require(apiKeyHashes.size() <= 64, "At most 64 API key identities are supported");
            apiKeyHashes.forEach((identity, hash) -> require(label(identity) && hash.matches("[a-f0-9]{64}"),
                    "Invalid API key identity or SHA-256 digest"));
            require(new HashSet<>(apiKeyHashes.values()).size() == apiKeyHashes.size(),
                    "API key digests must be unique");
            jwt = jwt == null ? new Jwt(null, null, null) : jwt;
        }

        @Override
        public String toString() {
            return "Auth[redacted]";
        }
    }

    public record Jwt(String issuer, String audience, String secretBase64) {

        public Jwt {
            if (secretBase64 != null && !secretBase64.isBlank()) {
                require(issuer != null && !issuer.isBlank() && audience != null && !audience.isBlank(),
                        "JWT requires an issuer and audience");
            }
        }

        public boolean configured() {
            return secretBase64 != null && !secretBase64.isBlank();
        }

        @Override
        public String toString() {
            return "Jwt[redacted]";
        }
    }

    public record Limits(
            int requestBytes,
            int responseBytes,
            int maxInFlight,
            Duration requestTimeout,
            Duration attemptTimeout,
            Duration connectTimeout,
            Duration redisTimeout) {

        public Limits {
            require(requestBytes >= 1 && requestBytes <= 1_048_576
                    && responseBytes >= 1 && responseBytes <= 4_194_304, "Invalid body byte limit");
            require(maxInFlight >= 1 && maxInFlight <= 256, "Invalid in-flight limit");
            require(durationBetween(requestTimeout, 100, 30_000)
                    && durationBetween(attemptTimeout, 50, requestTimeout.toMillis())
                    && durationBetween(connectTimeout, 10, attemptTimeout.toMillis())
                    && durationBetween(redisTimeout, 10, requestTimeout.toMillis()), "Invalid network deadlines");
        }
    }
}
