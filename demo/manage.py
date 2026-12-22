"""Start, stop, and verify the isolated GateFlow Compose project."""

import argparse
import base64
import concurrent.futures
import hashlib
import hmac
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parents[1]
PROJECT = os.environ.get("GATEFLOW_DEMO_PROJECT", "gateflow")
if not re.fullmatch(r"gateflow(?:-[a-z0-9][a-z0-9-]{0,40})?", PROJECT):
    raise ValueError("Invalid GateFlow Compose project name")
LOCAL = ROOT / ".local"
if PROJECT != "gateflow":
    LOCAL /= PROJECT
ENV_FILE = LOCAL / "demo.env"
KEY_FILE = LOCAL / "demo-credentials.json"
ISSUER = "https://issuer.gateflow.invalid"
PORTS = tuple(int(os.environ.get(key, default)) for key, default in
              (("GATEFLOW_A_PORT", "8080"), ("GATEFLOW_B_PORT", "8081")))
MANAGEMENT = tuple(int(os.environ.get(key, default)) for key, default in
                   (("GATEFLOW_A_MGMT", "9091"), ("GATEFLOW_B_MGMT", "9092")))


def credentials():
    LOCAL.mkdir(mode=0o700, parents=True, exist_ok=True)
    result = json.loads(KEY_FILE.read_text(encoding="utf-8")) if KEY_FILE.exists() else {}
    for key in ("api_key", "grafana_password", "admin_token", "db_password"):
        if key not in result:
            result[key] = secrets.token_urlsafe(32)
    if "jwt_secret" not in result:
        result["jwt_secret"] = base64.b64encode(secrets.token_bytes(32)).decode()
    write_private(KEY_FILE, json.dumps(result))
    write_private(ENV_FILE, "\n".join([
        f"GATEFLOW_API_KEY_SHA256={hashlib.sha256(result['api_key'].encode()).hexdigest()}",
        f"GATEFLOW_JWT_SECRET_BASE64={result['jwt_secret']}",
        f"GATEFLOW_GRAFANA_PASSWORD={result['grafana_password']}",
        f"GATEFLOW_ADMIN_SHA256={hashlib.sha256(result['admin_token'].encode()).hexdigest()}",
        f"GATEFLOW_DB_PASSWORD={result['db_password']}",
        ""
    ]))
    return result


def write_private(path, content):
    if path.exists() and path.read_text(encoding="utf-8") == content:
        return
    temporary = path.with_suffix(f".{secrets.token_hex(6)}.tmp")
    with os.fdopen(os.open(temporary, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600),
                   "w", encoding="utf-8") as target:
        target.write(content)
    temporary.replace(path)


def compose(*args):
    # Compose prefers process environment. Keep this fixture independent of host credentials.
    env = os.environ.copy()
    for variable in ("GATEFLOW_API_KEY_SHA256", "GATEFLOW_JWT_SECRET_BASE64", "GATEFLOW_GRAFANA_PASSWORD",
                     "GATEFLOW_ADMIN_SHA256", "GATEFLOW_DB_PASSWORD"):
        env.pop(variable, None)
    subprocess.run(["docker", "compose", "--project-name", PROJECT, "--env-file", str(ENV_FILE), *args],
                   cwd=ROOT, env=env, check=True)


def jwt(settings, subject, **overrides):
    def encode(value):
        return base64.urlsafe_b64encode(value).rstrip(b"=").decode()

    claims = {"iss": ISSUER, "aud": "gateflow", "sub": subject, "exp": int(time.time()) + 600}
    claims.update(overrides)
    header = encode(b'{"alg":"HS256","typ":"JWT"}')
    payload = encode(json.dumps(claims, separators=(",", ":")).encode())
    inputs = f"{header}.{payload}"
    signature = hmac.digest(base64.b64decode(settings["jwt_secret"]), inputs.encode(), "sha256")
    return f"Bearer {inputs}.{encode(signature)}"


def request(port, path, *, method="GET", body=None, headers=None, chunked=False):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
    try:
        connection.request(method, path, body=body, headers=headers or {}, encode_chunked=chunked)
        response = connection.getresponse()
        return response.status, {key.lower(): value for key, value in response.getheaders()}, response.read()
    finally:
        connection.close()


def expect(outcome, status, context):
    actual, headers, body = outcome
    if actual != status:
        raise AssertionError(f"{context}: expected HTTP {status}, observed HTTP {actual}")
    return headers, body


def await_status(port, path, wanted):
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        try:
            if request(port, path)[0] == wanted:
                return
        except OSError:
            pass
        time.sleep(0.3)
    raise AssertionError(f"Port {port} did not return HTTP {wanted} from {path}")


def smoke(settings, faults):
    for management in MANAGEMENT:
        await_status(management, "/actuator/health/readiness", 200)
        _, body = expect(request(management, "/actuator/health"), 200, "management health")
        health = json.loads(body)
        assert health["status"] == "UP" and not {"components", "details"}.intersection(health)
        expect(request(management, "/actuator/env"), 404, "environment endpoint disabled")
        expect(request(management, "/actuator/configprops"), 404, "configuration endpoint disabled")
    first, second = PORTS
    for port in PORTS:
        expect(request(port, "/actuator/prometheus"), 404, "management listener isolation")
        expect(request(port, "/api/orders"), 401, "missing credentials")
        expect(request(port, "/api/orders", headers={"X-Api-Key": "a" * 43}), 401, "invalid key")
        expect(request(port, "/api/orders", headers={"Authorization": "Bearer malformed"}), 401, "malformed JWT")
        expect(request(port, "/api/orders-invalid"), 404, "prefix boundary")
    print("Management health omitted details, environment/configuration endpoints were disabled, and metrics stayed off proxy ports.")
    check_auth_proxy(settings, first, second)
    script = (ROOT / "src/main/resources/lua/token-bucket.lua").read_text(encoding="utf-8")
    fixture = (ROOT / "demo/test_token_bucket.lua").read_text(encoding="utf-8")
    compose("exec", "-T", "redis", "redis-cli", "-e", "--raw", "EVAL",
            fixture.replace("-- INSERT TOKEN BUCKET SCRIPT", script), "0")
    check_shared_quota(settings, first, second)
    if faults:
        check_failures(first)
    for management in MANAGEMENT:
        _, metrics = expect(request(management, "/actuator/prometheus"), 200, "Prometheus scrape")
        assert b"gateflow_request_seconds_count" in metrics
        assert b"gateflow_upstream_available" in metrics
    print("Verified Prometheus-format request and upstream metrics on both management listeners.")
    check_observability()
    print("GateFlow smoke passed.")


def check_observability():
    prometheus = int(os.environ.get("GATEFLOW_PROMETHEUS_PORT", "9090"))
    grafana = int(os.environ.get("GATEFLOW_GRAFANA_PORT", "3000"))
    await_status(prometheus, "/-/ready", 200)
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        _, raw = expect(request(prometheus, "/api/v1/query?query=up%7Bjob%3D%22gateflow%22%7D"),
                        200, "Prometheus target query")
        targets = json.loads(raw)["data"]["result"]
        if {item["metric"]["instance"] for item in targets if item["value"][1] == "1"} == {
                "gateway-a:9091", "gateway-b:9091"}:
            break
        time.sleep(1)
    else:
        raise AssertionError("Prometheus did not scrape both gateway replicas")
    _, raw = expect(request(prometheus, "/api/v1/query?query=sum%28gateflow_request_seconds_count%29"),
                    200, "Prometheus request counter")
    assert float(json.loads(raw)["data"]["result"][0]["value"][1]) > 0
    await_status(grafana, "/api/health", 200)
    _, raw = expect(request(grafana, "/api/dashboards/uid/gateflow"), 200, "Grafana provisioning")
    assert len(json.loads(raw)["dashboard"]["panels"]) >= 4
    _, raw = expect(request(grafana, "/api/datasources/uid/gateflow-prometheus/health"),
                    200, "Grafana datasource connectivity")
    assert json.loads(raw)["status"] == "OK"
    print("Prometheus scraped both gateways and returned request counts. Grafana reached Prometheus and loaded four panels.")


def check_auth_proxy(settings, first, second):
    key = {"X-Api-Key": settings["api_key"]}
    outgoing = key | {"Content-Type": "application/json", "X-Demo-Client": "demo",
                      "X-GateFlow-Identity": "spoof", "Forwarded": "for=192.0.2.1",
                      "X-Forwarded-For": "192.0.2.1", "Connection": "X-Demo-Hop",
                      "X-Demo-Hop": "remove", "Cookie": "fixture=remove"}
    body = b'{"order":42}'
    headers, raw = expect(request(first, "/api/orders/create?sku=a%2Fb&tag=x+z&tag=",
                                  method="POST", headers=outgoing, body=body), 201, "authenticated POST")
    echo = json.loads(raw)
    assert echo["path"] == "/api/orders/create" and echo["method"] == "POST"
    assert echo["query"] == "sku=a%2Fb&tag=x+z&tag=" and echo["body"] == body.decode()
    assert echo["identity"] == "key:demo-client" and echo["clientHeader"] == "demo"
    assert not echo["credentialsPresent"] and not echo["untrustedContextPresent"]
    assert "x-demo-response-hop" not in headers
    assert headers.get("cache-control") == "no-store"
    good_jwt = {"Authorization": jwt(settings, "smoke-" + secrets.token_hex(6))}
    for claims in ({"iss": "wrong"}, {"aud": "wrong"}, {"exp": 1}, {"exp": None}):
        bad = {"Authorization": jwt(settings, "claims-check", **claims)}
        expect(request(second, "/api/orders", headers=bad), 401, "JWT claims")
    expect(request(second, "/api/orders", headers=good_jwt | key), 401, "ambiguous credentials")
    _, raw = expect(request(second, "/api/orders?sku=42", headers=good_jwt), 200, "verified JWT")
    assert json.loads(raw)["identity"].startswith("jwt:smoke-")
    expect(request(first, "/api/catalog/missing"), 404, "upstream status")
    expect(request(first, "/api/catalog", method="POST"), 405, "route methods")
    expect(request(first, "/api/orders/../catalog", headers=good_jwt), 400, "path validation")
    expect(request(first, "/api/orders/body", method="POST", headers=good_jwt,
                   body=(b"x" * 65_536 for _ in range(5)), chunked=True), 413, "chunked request body limit")
    expect(request(first, "/api/catalog/blob"), 502, "upstream body limit")
    nodes = [expect(request(second, "/api/catalog"), 200, "round robin")[0]["x-demo-upstream"]
             for _ in range(6)]
    assert set(nodes) == {"upstream-a", "upstream-b"} and all(a != b for a, b in zip(nodes, nodes[1:]))
    print("Verified both auth modes, strict routes, POST/query/status, header filtering, body limits, and round robin.")


def check_shared_quota(settings, first, second):
    header = {"Authorization": jwt(settings, "burst-" + secrets.token_hex(8))}
    start = time.monotonic()
    for port in PORTS:
        expect(request(port, "/api/orders", headers=header), 200, "initial debit")
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as workers:
        replies = list(workers.map(lambda i: request(PORTS[i % 2], "/api/orders", headers=header), range(32)))
    elapsed = time.monotonic() - start
    accepted = sum(reply[0] == 200 for reply in replies) + len(PORTS)
    denied = sum(reply[0] == 429 for reply in replies)
    assert elapsed < 1.0, f"Burst crossed refill boundary at {elapsed:.3f}s"
    assert (accepted, denied) == (12, 22), f"Shared quota observed {accepted} admissions and {denied} denials"
    assert all(reply[1].get("retry-after") == "1" for reply in replies if reply[0] == 429)
    isolated = {"Authorization": jwt(settings, "isolated-" + secrets.token_hex(8))}
    expect(request(first, "/api/orders", headers=isolated), 200, "identity isolation")
    time.sleep(max(0, start + 1.15 - time.monotonic()))
    expect(request(second, "/api/orders", headers=header), 200, "bucket refill")
    print(f"Shared Redis quota across {first}/{second}: {accepted} admitted, {denied} denied in {elapsed:.3f}s.")
    print("Verified Retry-After, isolated identity, and Redis-time refill.")


def check_failures(first):
    started = time.monotonic()
    expect(request(first, "/api/catalog/slow"), 504, "two bounded upstream timeouts")
    duration = time.monotonic() - started
    assert duration < 3.5, f"Timeout exceeded bound: {duration:.3f}s"
    print(f"Both slow upstreams returned gateway HTTP 504 in {duration:.3f}s.")
    try:
        compose("stop", "-t", "1", "upstream-a")
        for _ in range(7):
            headers, _ = expect(request(first, "/api/catalog"), 200, "GET failover")
            assert headers.get("x-demo-upstream") == "upstream-b"
        compose("stop", "-t", "1", "upstream-b")
        started = time.monotonic()
        codes = [request(first, "/api/catalog")[0] for _ in range(4)]
        assert set(codes) <= {502, 503, 504} and 503 in codes and time.monotonic() - started < 5
        print(f"Stopped both upstreams: {codes}, including open-circuit fast rejection.")
    finally:
        compose("start", "upstream-a", "upstream-b")
    observed = set()
    deadline = time.monotonic() + 20
    while len(observed) < 2 and time.monotonic() < deadline:
        status, headers, _ = request(first, "/api/catalog")
        if status == 200:
            observed.add(headers["x-demo-upstream"])
        time.sleep(0.2)
    assert observed == {"upstream-a", "upstream-b"}, "Both circuits must recover"
    try:
        compose("stop", "-t", "1", "redis")
        for port, management in zip(PORTS, MANAGEMENT):
            headers, body = expect(request(port, "/api/catalog"), 503, "fail-closed quota")
            assert headers.get("cache-control") == "no-store" and json.loads(body)["error"] == "quota_unavailable"
            await_status(management, "/actuator/health/readiness", 503)
            expect(request(management, "/actuator/health/liveness"), 200, "liveness while Redis is offline")
    finally:
        compose("start", "redis")
    for port, management in zip(PORTS, MANAGEMENT):
        await_status(management, "/actuator/health/readiness", 200)
        expect(request(port, "/api/catalog"), 200, "Redis recovered")
    print("Verified upstream recovery, Redis outage on both replicas, readiness, and recovery.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    subcommands = parser.add_subparsers(dest="command", required=True)
    for command in ("up", "down", "credentials", "smoke"):
        subcommands.add_parser(command)
    subcommands.choices["smoke"].add_argument("--faults", action="store_true")
    args = parser.parse_args()
    settings = credentials()
    if args.command == "up":
        compose("build", "gateway-a", "dashboard")
        compose("up", "-d", "--wait", "--wait-timeout", "90", "--no-build")
    elif args.command == "down":
        compose("down")
    elif args.command == "smoke":
        smoke(settings, args.faults)
    else:
        print("Local demo credentials are ready in .local/.")


if __name__ == "__main__":
    try:
        main()
    except (AssertionError, OSError, subprocess.CalledProcessError) as error:
        print(f"GateFlow check failed: {error}", file=sys.stderr)
        sys.exit(1)
