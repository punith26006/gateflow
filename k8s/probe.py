"""Functional checks run from an in-cluster fixture pod."""

import base64
from concurrent.futures import ThreadPoolExecutor
from collections import Counter
import hmac
import http.client
import json
import secrets
import sys
import time


def request(host, path, headers=None, port=8080):
    conn = http.client.HTTPConnection(host, port, timeout=5)
    try:
        conn.request("GET", path, headers=headers or {})
        response = conn.getresponse()
        response.read()
        return response.status, dict((key.lower(), value) for key, value in response.getheaders())
    except (OSError, http.client.HTTPException):
        return 0, {}
    finally:
        conn.close()


def token(key):
    def encoded(data):
        return base64.urlsafe_b64encode(data).rstrip(b"=")

    header = encoded(b'{"alg":"HS256","typ":"JWT"}')
    claims = encoded(json.dumps({"iss": "https://issuer.gateflow.invalid", "aud": "gateflow",
                                 "exp": int(time.time()) + 180, "sub": "kube-" + secrets.token_hex(8)}).encode())
    content = header + b"." + claims
    return "Bearer " + (content + b"." + encoded(hmac.digest(base64.b64decode(key), content, "sha256"))).decode()


def quota(config):
    peers = config["ips"]
    warmed = [request(peer, "/api/catalog")[0] for peer in peers]
    if warmed != [200] * len(peers):
        raise RuntimeError(f"Replica warm-up did not pass: {warmed}")
    authorization = {"Authorization": token(config["jwt_secret"])}
    count = max(24, len(peers) * 6)
    started = time.monotonic()
    with ThreadPoolExecutor(max_workers=count) as workers:
        replies = list(workers.map(lambda index: request(peers[index % len(peers)], "/api/orders", authorization), range(count)))
    codes = Counter(status for status, _ in replies)
    return {"replicas": len(peers), "requests": count, "accepted": codes[200], "denied": codes[429], "statuses": dict(codes),
            "seconds": round(time.monotonic() - started, 3),
            "retry_after": all("retry-after" in headers for status, headers in replies if status == 429)}


def verify(config):
    service = config["service"]
    kind = config["scenario"]
    if kind == "quota":
        return quota(config)
    if kind == "public":
        return {"status": request(service, "/api/catalog")[0]}
    if kind == "boundary":
        return {"public": request(service, "/api/catalog")[0],
                "valid": request(service, "/api/orders", {"X-API-Key": config["adc"]})[0],
                "invalid": request(service, "/api/orders", {"X-API-Key": "x" * 43})[0],
                "management": request(service + "-metrics", "/actuator/prometheus", port=9091)[0]}
    if kind == "policy":
        return {"pods": [request(host, "/api/catalog")[0] for host in config["ips"]],
                "service": request(service, "/api/catalog")[0],
                "management": request(service + "-metrics", "/actuator/prometheus", port=9091)[0]}
    if kind == "survivor":
        results = [request(service, "/api/catalog") for _ in range(4)]
        return {"statuses": [status for status, _ in results],
                "upstreams": [headers.get("x-demo-upstream") for _, headers in results]}
    if kind == "outage":
        return {"statuses": [request(host, "/api/catalog")[0] for host in config["ips"]]}
    raise ValueError("Unknown probe scenario")


print(json.dumps(verify(json.load(sys.stdin))))
