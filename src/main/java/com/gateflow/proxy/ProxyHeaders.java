package com.gateflow.proxy;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import com.gateflow.auth.RequestAuthentication.Identity;
import org.springframework.http.HttpHeaders;

final class ProxyHeaders {

    static final String IDENTITY = "X-GateFlow-Identity";
    private static final Set<String> HOP_BY_HOP = Set.of("connection", "keep-alive", "proxy-authenticate",
            "proxy-authorization", "proxy-authentication-info", "proxy-connection", "te", "trailer",
            "transfer-encoding", "upgrade");
    private static final Set<String> REQUEST_ONLY = Set.of("host", "expect", "authorization", "cookie",
            "x-api-key", "forwarded", "x-real-ip", "x-original-url", "x-rewrite-url",
            "x-authenticated-user", "x-remote-user", "remote-user", "x-client-cert");

    private ProxyHeaders() {}

    static HttpHeaders request(HttpHeaders inbound, Identity identity) {
        HttpHeaders outgoing = filtered(inbound, true, false);
        if (identity.verified()) {
            outgoing.set(IDENTITY, identity.id());
        }
        return outgoing;
    }

    static HttpHeaders response(HttpHeaders upstream, boolean preserveLength) {
        return filtered(upstream, false, preserveLength);
    }

    private static HttpHeaders filtered(HttpHeaders source, boolean request, boolean preserveLength) {
        var blocked = new HashSet<>(HOP_BY_HOP);
        for (String header : source.getOrEmpty("Connection")) {
            for (String token : header.split(",")) {
                blocked.add(token.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (request) {
            blocked.addAll(REQUEST_ONLY);
        } else {
            blocked.add("set-cookie");
            blocked.add("alt-svc");
        }
        if (!preserveLength) {
            blocked.add("content-length");
        }
        var result = new HttpHeaders();
        source.forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!blocked.contains(lower) && !lower.startsWith("x-gateflow-")
                    && (!request || !(lower.startsWith("x-forwarded-") || lower.startsWith("x-auth-request-")
                    || lower.startsWith("x-user-")))) {
                result.addAll(name, values);
            }
        });
        return result;
    }
}
