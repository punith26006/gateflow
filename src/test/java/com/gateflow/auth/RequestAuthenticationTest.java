package com.gateflow.auth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import com.gateflow.auth.RequestAuthentication.Identity;
import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.Auth;
import com.gateflow.config.GatewayConfig.AuthMode;
import com.gateflow.config.GatewayConfig.Jwt;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import reactor.test.StepVerifier;

import static com.gateflow.TestConfig.publicConfig;
import static com.gateflow.TestConfig.route;

class RequestAuthenticationTest {

    private static final String ISSUER = "https://issuer.example.invalid";
    private static final String AUDIENCE = "gateflow";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] secret = RANDOM.generateSeed(64);
    private final String key = Base64.getUrlEncoder().withoutPadding().encodeToString(RANDOM.generateSeed(32));
    private RequestAuthentication auth;

    @BeforeEach
    void setUp() throws Exception {
        var base = publicConfig(Map.of("one", URI.create("http://localhost:8000")),
                List.of(route("orders", "/api/orders", List.of("one"))));
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(key.getBytes(StandardCharsets.UTF_8)));
        var settings = new Auth(Map.of("client", digest),
                new Jwt(ISSUER, AUDIENCE, Base64.getEncoder().encodeToString(secret)));
        auth = new RequestAuthentication(new GatewayConfig(base.upstreams(), base.routes(), settings,
                base.limits(), base.quotaNamespace()));
    }

    @Test
    void verifiesKeyAndRejectsDuplicatesAndWrongMode() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(RequestAuthentication.API_KEY_HEADER, key);
        StepVerifier.create(auth.authenticate(AuthMode.EITHER, headers))
                .expectNext(new Identity("key:client", true)).verifyComplete();
        StepVerifier.create(auth.authenticate(AuthMode.JWT, headers)).verifyComplete();
        headers.add(RequestAuthentication.API_KEY_HEADER, key);
        StepVerifier.create(auth.authenticate(AuthMode.EITHER, headers)).verifyComplete();
    }

    @Test
    void publicRouteHasSharedAnonymousIdentityRegardlessOfHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(RequestAuthentication.API_KEY_HEADER, key);
        StepVerifier.create(auth.authenticate(AuthMode.PUBLIC, headers))
                .expectNext(new Identity("public", false)).verifyComplete();
    }

    @Test
    void jwtRequiresMatchingAlgorithmSignatureIssuerAudienceExpiryAndSubject() throws Exception {
        Date future = Date.from(Instant.now().plusSeconds(180));
        HttpHeaders valid = token(secret, JWSAlgorithm.HS256, ISSUER, AUDIENCE, future, "alice", null);
        StepVerifier.create(auth.authenticate(AuthMode.JWT, valid))
                .expectNext(new Identity("jwt:alice", true)).verifyComplete();
        List<HttpHeaders> rejected = List.of(
                token(secret, JWSAlgorithm.HS512, ISSUER, AUDIENCE, future, "alice", null),
                token(RANDOM.generateSeed(64), JWSAlgorithm.HS256, ISSUER, AUDIENCE, future, "alice", null),
                token(secret, JWSAlgorithm.HS256, "https://other.example.invalid", AUDIENCE, future, "alice", null),
                token(secret, JWSAlgorithm.HS256, ISSUER, "other", future, "alice", null),
                token(secret, JWSAlgorithm.HS256, ISSUER, AUDIENCE, null, "alice", null),
                token(secret, JWSAlgorithm.HS256, ISSUER, AUDIENCE, new Date(0), "alice", null),
                token(secret, JWSAlgorithm.HS256, ISSUER, AUDIENCE, future, "alice", future),
                token(secret, JWSAlgorithm.HS256, ISSUER, AUDIENCE, future, "with whitespace", null));
        for (HttpHeaders headers : rejected) {
            StepVerifier.create(auth.authenticate(AuthMode.EITHER, headers)).verifyComplete();
        }
    }

    private static HttpHeaders token(byte[] key, JWSAlgorithm algorithm, String issuer, String audience,
                                     Date expiry, String subject, Date notBefore) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).expirationTime(expiry)
                .subject(subject).notBeforeTime(notBefore).build();
        var token = new SignedJWT(new JWSHeader.Builder(algorithm).type(JOSEObjectType.JWT).build(), claims);
        token.sign(new MACSigner(key));
        var headers = new HttpHeaders();
        headers.setBearerAuth(token.serialize());
        return headers;
    }
}
