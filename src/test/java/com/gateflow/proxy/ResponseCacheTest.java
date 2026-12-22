package com.gateflow.proxy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import com.gateflow.routing.RequestTarget;
import java.net.URI;
import java.util.List;

import static com.gateflow.TestConfig.route;
import static org.assertj.core.api.Assertions.assertThat;

class ResponseCacheTest {

    @Test
    void cacheKeysFollowEffectiveSelectorsAndRouteRevision() {
        var target = RequestTarget.from(URI.create("/test?x=1"));
        var route = route("test", "/test", List.of("node"));
        var plain = new ProxyClient.Request(HttpMethod.GET, target, new HttpHeaders(), new byte[0]);
        var headers = new HttpHeaders();
        headers.set(HttpHeaders.ACCEPT_LANGUAGE, "en");
        var localized = new ProxyClient.Request(HttpMethod.GET, target, headers, new byte[0]);
        assertThat(ResponseCache.key(4, route, plain)).isNotEqualTo(ResponseCache.key(4, route, localized));
        assertThat(ResponseCache.key(4, route, localized)).isNotEqualTo(ResponseCache.key(5, route, localized));
    }

    @Test
    void requiresExplicitPublicFreshnessAndAllowsSupportedVary() {
        var headers = new HttpHeaders();
        headers.add("Cache-Control", "public, max-age=17");
        headers.add("Vary", "Accept-Language, ACCEPT");
        assertThat(ResponseCache.originTtl(headers)).isEqualTo(17);
        headers.add("Vary", "X-Custom");
        assertThat(ResponseCache.originTtl(headers)).isZero();
        headers.remove("Vary");
        headers.add("Set-Cookie", "fixture=1");
        assertThat(ResponseCache.originTtl(headers)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"max-age=17", "public", "public, max-age=0", "public, max-age=00, max-age=17",
            "public, max-age=17, max-age=30", "public, max-age=17, private", "public, max-age=17, no-store",
            "public, max-age=17, no-cache", "public, max-age=17, s-maxage=0"})
    void rejectsMissingAmbiguousOrRestrictiveDirectives(String controls) {
        var headers = new HttpHeaders();
        headers.set("Cache-Control", controls);
        assertThat(ResponseCache.originTtl(headers)).isZero();
    }
}
