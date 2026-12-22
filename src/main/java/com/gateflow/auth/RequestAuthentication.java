package com.gateflow.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import javax.crypto.spec.SecretKeySpec;

import com.gateflow.config.GatewayConfig;
import com.gateflow.config.GatewayConfig.AuthMode;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public final class RequestAuthentication {

    public static final String API_KEY_HEADER = "X-API-Key";
    private static final Pattern API_KEY = Pattern.compile("[A-Za-z0-9_-]{32,256}");
    private static final Pattern SUBJECT = Pattern.compile("[A-Za-z0-9._:@-]{1,128}");
    private static final Pattern COMPACT_JWT = Pattern.compile("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
    private final List<Key> keys;
    private final ReactiveJwtDecoder jwtDecoder;

    public RequestAuthentication(GatewayConfig config) {
        var auth = config.auth();
        keys = auth.apiKeyHashes().entrySet().stream()
                .map(entry -> new Key(entry.getKey(), HexFormat.of().parseHex(entry.getValue())))
                .toList();
        jwtDecoder = auth.jwt().configured() ? decoder(auth.jwt()) : null;
    }

    public Mono<Identity> authenticate(AuthMode mode, HttpHeaders headers) {
        if (mode == AuthMode.PUBLIC) {
            return Mono.just(new Identity("public", false));
        }
        List<String> apiKeys = headers.getOrEmpty(API_KEY_HEADER);
        List<String> auth = headers.getOrEmpty(HttpHeaders.AUTHORIZATION);
        if (apiKeys.size() == 1 && auth.isEmpty() && mode != AuthMode.JWT) {
            return Mono.justOrEmpty(verifyKey(apiKeys.getFirst()));
        }
        if (auth.size() == 1 && apiKeys.isEmpty() && mode != AuthMode.API_KEY && jwtDecoder != null) {
            String bearer = auth.getFirst();
            if (bearer.length() <= 4096 && bearer.regionMatches(true, 0, "Bearer ", 0, 7)) {
                String token = bearer.substring(7);
                if (COMPACT_JWT.matcher(token).matches()) {
                    return jwtDecoder.decode(token)
                            .map(jwt -> new Identity("jwt:" + jwt.getSubject(), true))
                            .onErrorResume(JwtException.class, ignored -> Mono.empty());
                }
            }
        }
        return Mono.empty();
    }

    private Identity verifyKey(String secret) {
        if (!API_KEY.matcher(secret).matches()) {
            return null;
        }
        byte[] digest = sha256(secret);
        String identity = null;
        for (Key key : keys) {
            if (MessageDigest.isEqual(key.digest(), digest)) {
                identity = key.identity();
            }
        }
        return identity == null ? null : new Identity("key:" + identity, true);
    }

    private static ReactiveJwtDecoder decoder(GatewayConfig.Jwt settings) {
        byte[] secret;
        try {
            secret = Base64.getDecoder().decode(settings.secretBase64());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("JWT key must be Base64");
        }
        if (secret.length < 32 || secret.length > 64) {
            throw new IllegalArgumentException("JWT key must be 32 to 64 bytes");
        }
        var decoder = NimbusReactiveJwtDecoder.withSecretKey(new SecretKeySpec(secret, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(settings.issuer()),
                jwt -> jwt.getExpiresAt() != null && jwt.getAudience() != null
                        && jwt.getAudience().contains(settings.audience())
                        && jwt.getSubject() != null && SUBJECT.matcher(jwt.getSubject()).matches()
                        ? OAuth2TokenValidatorResult.success()
                        : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    private static byte[] sha256(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private record Key(String identity, byte[] digest) {}

    public record Identity(String id, boolean verified) {}
}
