package com.gateflow.proxy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseCacheTest {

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
