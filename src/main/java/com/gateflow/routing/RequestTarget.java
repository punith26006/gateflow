package com.gateflow.routing;

import java.net.URI;
import java.util.Arrays;

public record RequestTarget(String rawPath, String rawQuery) {

    public static RequestTarget from(URI uri) {
        String raw = uri.getRawPath();
        String decoded = uri.getPath();
        if (raw == null || !raw.startsWith("/") || invalidPath(raw, decoded)) {
            throw new IllegalArgumentException("Invalid request path");
        }
        return new RequestTarget(raw, uri.getRawQuery());
    }

    private static boolean invalidPath(String raw, String decoded) {
        return decoded.contains("//") || decoded.indexOf('\\') >= 0 || decoded.indexOf(';') >= 0
                || decoded.indexOf('%') >= 0 || decoded.indexOf('\uFFFD') >= 0
                || decoded.chars().anyMatch(Character::isISOControl)
                || raw.split("/", -1).length != decoded.split("/", -1).length
                || Arrays.stream(decoded.split("/", -1)).anyMatch(part -> part.equals(".") || part.equals(".."));
    }

    public URI at(URI origin) {
        return URI.create(origin.toString() + rawPath + (rawQuery == null ? "" : "?" + rawQuery));
    }
}
