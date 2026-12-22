"""Check public TLS, read-only exposure and liveness without administrative credentials."""

import argparse
from datetime import datetime, timezone
import http.client
import json
import socket
import ssl
import time
from urllib.parse import urlsplit


def request(url, method="GET", connect=None, context=None):
    parsed = urlsplit(url)
    if parsed.scheme == "https":
        connection = http.client.HTTPSConnection(parsed.hostname, parsed.port, timeout=6, context=context)
    else:
        connection = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=6)
    if connect:
        connection._create_connection = lambda address, timeout, source: socket.create_connection(
            (connect, address[1]), timeout, source
        )
    try:
        connection.request(method, parsed.path or "/")
        response = connection.getresponse()
        return response.status, {key.lower(): value for key, value in response.getheaders()}, response.read(128 * 1024)
    finally:
        connection.close()


def expect(status, response, label):
    if response[0] != status:
        raise RuntimeError(f"{label}: expected HTTP {status}, got {response[0]}")
    return response[1], response[2]


def smoke(base, http_port, connect, ca):
    context = ssl.create_default_context(cafile=ca)
    parsed = urlsplit(base)
    if parsed.scheme != "https" or not parsed.hostname or parsed.path or parsed.username or parsed.query or parsed.fragment:
        raise ValueError("Use an HTTPS origin without path, user info or query")
    redirect, _ = expect(308, request(f"http://{parsed.hostname}:{http_port}/", connect=connect), "HTTP redirect")
    target = urlsplit(redirect.get("location", ""))
    if (target.scheme, target.hostname, target.port or 443, target.path) != (
        "https", parsed.hostname, parsed.port or 443, "/"
    ):
        raise RuntimeError("Unexpected redirect destination")

    def secure(path, method="GET"):
        return request(base + path, method=method, connect=connect, context=context)

    headers, page = expect(200, secure("/"), "public dashboard")
    if ("strict-transport-security" not in headers or "content-security-policy" not in headers
            or b"GateFlow live demo" not in page):
        raise RuntimeError("Public page or expected security headers are missing")
    for path in ("/status.css", "/status.js"):
        expect(200, secure(path), f"public asset {path}")
    for path in ("/control/routes", "/control/metrics", "/actuator/prometheus", "/actuator/health",
                 "/api/orders", "/api/catalog/slow", "/api/v1/query", "/grafana/", "/health"):
        expect(404, secure(path), f"private endpoint {path}")
    expect(405, secure("/api/catalog", method="POST"), "public mutation rejection")
    _, catalog = expect(200, secure("/api/catalog"), "public catalog")
    if json.loads(catalog)["path"] != "/api/catalog":
        raise RuntimeError("Public catalog did not pass through GateFlow")
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        status, _, raw = secure("/status.json")
        if status == 200:
            stats = json.loads(raw)
            if set(stats) != {"updated_at", "healthy_replicas", "catalog_requests", "open_circuits"}:
                raise RuntimeError("Unexpected public metric fields")
            timestamp = datetime.fromisoformat(stats["updated_at"])
            age = (datetime.now(timezone.utc) - timestamp).total_seconds()
            if 0 <= age <= 30 and stats["healthy_replicas"] == 2 and type(stats["catalog_requests"]) is int:
                print("TLS, HTTP redirect, read-only catalog, private routes and aggregate metrics passed.")
                return
        time.sleep(1)
    raise RuntimeError("Public metrics did not report two healthy gateways and a catalog counter")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="HTTPS origin with the real DNS name")
    parser.add_argument("--http-port", type=int, default=80)
    parser.add_argument("--connect", help="Connect to this address while preserving Host and TLS SNI")
    parser.add_argument("--ca", help="Optional local-test CA")
    args = parser.parse_args()
    smoke(args.base, args.http_port, args.connect, args.ca)
