"""Verify PostgreSQL control-plane and optional route policies against Compose."""

from concurrent.futures import ThreadPoolExecutor
import json
import secrets
import sys
import time

from manage import MANAGEMENT, PORTS, ROOT, await_status, compose, credentials, expect, jwt, request


def document(outcome, status, label):
    headers, raw = expect(outcome, status, label)
    return headers, json.loads(raw)


class ControlChecks:
    def __init__(self):
        self.headers = {"Authorization": "Bearer " + credentials()["admin_token"]}
        self.fixture = "check-" + secrets.token_hex(5)
        self.path = "/" + self.fixture

    def call(self, port, path, method="GET", route=None, tag=None):
        headers = self.headers.copy()
        if tag is not None:
            headers["If-Match"] = tag
        if route is not None:
            headers["Content-Type"] = "application/json"
        return request(port, "/control/" + path, method=method, headers=headers,
                       body=json.dumps(route).encode() if route is not None else None)

    def draft(self, name=None):
        return {
            "id": name or self.fixture, "prefix": "/" + (name or self.fixture), "enabled": True,
            "methods": ["GET", "HEAD"], "auth": "PUBLIC", "upstreams": ["upstream-a", "upstream-b"],
            "capacity": 100, "refillPerSecond": 10, "balance": "ROUND_ROBIN",
            "algorithm": "TOKEN_BUCKET", "cacheSeconds": 0, "windowSeconds": 0,
        }

    def snapshot(self, port=PORTS[0]):
        return document(self.call(port, "routes"), 200, "read stored routes")

    def create(self, route):
        tag = self.snapshot()[0]["etag"]
        return document(self.call(PORTS[0], "routes", "POST", route, tag), 201, "create route")[1]["revision"]

    def replace(self, route):
        tag = self.snapshot()[0]["etag"]
        result = self.call(PORTS[0], "routes/" + route["id"], "PUT", route, tag)
        return document(result, 200, "edit route")[1]["revision"]

    def delete(self, route_id):
        tag = self.snapshot()[0]["etag"]
        result = self.call(PORTS[0], "routes/" + route_id, "DELETE", tag=tag)
        return document(result, 200, "delete route")[1]["revision"]

    def wait_for(self, revision):
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline:
            replicas = [document(self.call(port, "state"), 200, "read active revision")[1] for port in PORTS]
            if all(replica["activeRevision"] >= revision and replica["sourceHealthy"] for replica in replicas):
                return
            time.sleep(0.15)
        raise AssertionError(f"Replicas did not converge to revision {revision}")

    def traffic(self, path, status):
        for port in PORTS:
            expect(request(port, path), status, f"route behavior on {port}")

    def run(self):
        first, second = PORTS
        for port in PORTS:
            expect(request(port, "/control/routes"), 401, "unauthenticated control")
            expect(request(port, "/control/routes", headers={"Authorization": "Bearer " + "a" * 43}),
                   401, "incorrect administrator token")
        route = self.draft()
        original_headers, original = self.snapshot()
        self.verify_credential_boundaries(route, original_headers["etag"])
        expect(self.call(first, "routes", "POST", route), 428, "precondition required")
        for invalid in (route | {"upstreams": ["http://example.invalid:80"]},
                        route | {"prefix": "/control/routes"},
                        route | {"prefix": original["routes"][0]["prefix"]},
                        route | {"balnce": "ROUND_ROBIN"},
                        route | {"auth": "JWT", "cacheSeconds": 20}):
            expect(self.call(first, "routes", "POST", invalid, original_headers["etag"]), 400, "invalid plan")
        assert self.snapshot()[1]["revision"] == original["revision"]
        self.traffic(self.path, 404)
        revision = self.create(route)
        self.wait_for(revision)
        self.traffic(self.path, 200)
        route, revision = self.conflict(route)
        self.wait_for(revision)
        self.traffic(self.path, 404)
        self.traffic(route["prefix"], 200)
        self.wait_for(self.replace(route | {"enabled": False}))
        self.traffic(route["prefix"], 404)
        self.wait_for(self.replace(route))
        self.traffic(route["prefix"], 200)
        self.outage(route)
        self.sliding_and_cache()
        self.wait_for(self.delete(route["id"]))
        self.traffic(route["prefix"], 404)
        print("Verified authenticated CRUD, validation before activation, PostgreSQL failure and persistence, "
              "concurrent revisions, and replica convergence.")

    def verify_credential_boundaries(self, route, tag):
        settings = credentials()
        api_key = {"X-API-Key": settings["api_key"]}
        access_token = {"Authorization": jwt(settings, self.fixture)}
        for port in PORTS:
            expect(request(port, "/api/orders", headers=api_key), 200, "data-plane API key")
            expect(request(port, "/api/orders", headers=access_token), 200, "data-plane JWT")
            expect(request(port, "/api/orders", headers=self.headers), 401, "admin token is not client auth")
            for client_headers in (api_key, access_token):
                headers, _ = expect(request(port, "/control/routes", headers=client_headers), 401,
                                    "client credentials cannot read control routes")
                assert headers.get("www-authenticate") == "Bearer"
                assert headers.get("cache-control") == "no-store"
                expect(request(port, "/control/routes", method="POST", body=json.dumps(route).encode(),
                               headers=client_headers | {"Content-Type": "application/json", "If-Match": tag}),
                       401, "client credentials cannot write control routes")
        assert self.snapshot()[0]["etag"] == tag
        print("Both replicas separated client and administrator credentials; rejected writes left the revision unchanged.")

    def conflict(self, route):
        tag = self.snapshot()[0]["etag"]
        drafts = [route | {"prefix": route["prefix"] + suffix} for suffix in ("-one", "-two")]
        with ThreadPoolExecutor(max_workers=2) as workers:
            futures = [workers.submit(self.call, port, "routes/" + route["id"], "PUT", draft, tag)
                       for port, draft in zip(PORTS, drafts)]
            replies = [future.result() for future in futures]
        assert sorted(reply[0] for reply in replies) == [200, 412]
        winner = next(index for index, reply in enumerate(replies) if reply[0] == 200)
        revision = json.loads(replies[winner][2])["revision"]
        return drafts[winner], revision

    def outage(self, route):
        revision = self.snapshot()[1]["revision"]
        try:
            compose("stop", "-t", "1", "postgres")
            for port, management in zip(PORTS, MANAGEMENT):
                expect(self.call(port, "routes"), 503, "database unavailable")
                expect(self.call(port, "routes/" + route["id"], "DELETE", tag=f'"{revision}"'),
                       503, "write fails closed while database is unavailable")
                expect(request(management, "/actuator/health/readiness"), 200, "last-known-good readiness")
            self.traffic(route["prefix"], 200)
            compose("restart", "gateway-b")
            await_status(PORTS[1], route["prefix"], 503)
            await_status(MANAGEMENT[1], "/actuator/health/readiness", 503)
            _, cold = document(request(PORTS[1], route["prefix"]), 503, "cold replica awaits persisted configuration")
            assert cold["error"] == "route_snapshot_unavailable"
            expect(request(PORTS[0], route["prefix"]), 200, "warm replica stays available")
        finally:
            compose("up", "-d", "--no-deps", "--force-recreate", "--wait", "--wait-timeout", "60", "postgres")
        self.wait_for(revision)
        assert any(item["id"] == route["id"] for item in self.snapshot()[1]["routes"])
        self.traffic(route["prefix"], 200)

    def sliding_and_cache(self):
        script = (ROOT / "src/main/resources/lua/sliding-window.lua").read_text(encoding="utf-8")
        fixture = (ROOT / "demo/test_sliding_window.lua").read_text(encoding="utf-8")
        compose("exec", "-T", "redis", "redis-cli", "-e", "--raw", "EVAL",
                fixture.replace("-- INSERT SLIDING WINDOW SCRIPT", script), "0")
        sliding = self.draft(self.fixture + "-slide") | {
            "algorithm": "SLIDING_WINDOW", "capacity": 3, "windowSeconds": 2, "refillPerSecond": 0,
        }
        cache = self.draft(self.fixture + "-cache") | {
            "cacheSeconds": 2, "balance": "LEAST_CONNECTIONS",
        }
        self.wait_for(self.create(sliding))
        with ThreadPoolExecutor(max_workers=10) as workers:
            replies = list(workers.map(lambda i: request(PORTS[i % 2], sliding["prefix"]), range(10)))
        assert [response[0] for response in replies].count(200) == 3
        assert [response[0] for response in replies].count(429) == 7
        time.sleep(2.05)
        expect(request(PORTS[1], sliding["prefix"]), 200, "sliding window aging")
        self.wait_for(self.create(cache))
        port = PORTS[0]
        path = cache["prefix"] + "/cached/echo?a=1"
        headers = {"Accept-Language": "en"}
        miss, first = expect(request(port, path, headers=headers | {"X-Demo-Client": "fixture-a"}), 200, "cache miss")
        hit, second = expect(request(port, path, headers=headers | {"X-Demo-Client": "fixture-b"}), 200, "cache hit")
        assert miss["x-gateflow-cache"] == "MISS" and hit["x-gateflow-cache"] == "HIT"
        assert first == second and json.loads(first)["clientHeader"] is None
        assert expect(request(port, path + "2", headers=headers), 200, "query isolation")[0]["x-gateflow-cache"] == "MISS"
        assert expect(request(port, path, headers={"Accept-Language": "fr"}), 200, "Vary isolation")[0]["x-gateflow-cache"] == "MISS"
        for credentials_header in ({"Authorization": "Bearer fixture"}, {"Cookie": "fixture=1"}, {"X-API-Key": "fixture"}):
            received, _ = expect(request(port, path, headers=headers | credentials_header), 200, "cache credential bypass")
            assert "x-gateflow-cache" not in received
        for suffix in ("private", "cookie", "unknown-vary"):
            for _ in range(2):
                received, _ = expect(request(port, cache["prefix"] + "/cached/" + suffix), 200, "cache exclusion")
                assert received["x-gateflow-cache"] == "MISS" and "set-cookie" not in received
        time.sleep(1.05)
        assert expect(request(port, path, headers=headers), 200, "cache expiry")[0]["x-gateflow-cache"] == "MISS"
        self.wait_for(self.delete(cache["id"]))
        self.wait_for(self.delete(sliding["id"]))
        print("Sliding window admitted exactly 3 of 10 across both gateways. Cache hit, query/Vary isolation, "
              "credential exclusions, and origin TTL verified.")

    def clean(self):
        _, snapshot = self.snapshot()
        for route in snapshot["routes"]:
            if route["id"] in {self.fixture, self.fixture + "-slide", self.fixture + "-cache"}:
                self.wait_for(self.delete(route["id"]))


if __name__ == "__main__":
    checks = ControlChecks()
    try:
        checks.run()
    except Exception:
        try:
            checks.clean()
        except Exception as cleanup_failure:
            print(f"Could not remove temporary route {checks.fixture}: {cleanup_failure}", file=sys.stderr)
        raise
    else:
        checks.clean()
