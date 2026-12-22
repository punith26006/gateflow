"""Additional final-audit checks against a disposable GateFlow Compose project."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import http.client
import socket
from threading import Event
import time

from control_test import ControlChecks, document
from manage import MANAGEMENT, PORTS, PROJECT, await_status, compose, credentials, expect, request


def expect_probe(checks, upstream, expected):
    deadline = time.monotonic() + 22
    values = []
    while time.monotonic() < deadline:
        _, metrics = document(checks.call(PORTS[0], "metrics"), 200, "probe telemetry")
        values = [item["value"][1] for item in metrics["probes"] if item["metric"]["upstream"] == upstream]
        if len(values) == 2 and values == [str(expected)] * 2:
            return
        time.sleep(0.5)
    raise AssertionError(f"Both probe readings did not become {expected} for {upstream}. Last samples: {values}")


def isolated_upstream_failures(checks):
    for stopped, survivor in (("upstream-a", "upstream-b"), ("upstream-b", "upstream-a")):
        expect_probe(checks, survivor, 1)
        try:
            compose("stop", "-t", "1", stopped)
            for port in PORTS:
                for _ in range(4):
                    headers, _ = expect(request(port, "/api/catalog"), 200, "single upstream failure")
                    assert headers.get("x-demo-upstream") == survivor
            expect_probe(checks, stopped, 0)
        finally:
            compose("start", stopped)
        expect_probe(checks, stopped, 1)
        print(f"{stopped}: traffic continued through {survivor} on both replicas, probes showed down then up.")


def gateway_recovery(checks):
    revision = checks.snapshot()[1]["revision"]
    try:
        compose("stop", "-t", "1", "gateway-a")
        try:
            request(PORTS[0], "/api/catalog")
        except OSError:
            pass
        else:
            raise AssertionError("Stopped gateway listener is still accepting requests")
        expect(request(PORTS[1], "/api/catalog"), 200, "surviving gateway")
    finally:
        compose("start", "gateway-a")
    await_status(MANAGEMENT[0], "/actuator/health/readiness", 200)
    checks.wait_for(revision)
    checks.traffic("/api/catalog", 200)
    print("Gateway A stopped and restarted. Gateway B served traffic, and A reloaded the persisted revision.")


def update_under_traffic(checks):
    route = checks.draft()
    original = route["prefix"]
    updated = original + "-moved"
    checks.wait_for(checks.create(route))
    stop = Event()
    started = [Event(), Event()]
    observations = [set(), set()]

    def sample(index):
        while not stop.is_set():
            for path in (original, updated):
                observations[index].add((path, request(PORTS[index], path)[0]))
            started[index].set()
            stop.wait(0.025)

    with ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(sample, index) for index in range(2)]
        try:
            assert all(event.wait(6) for event in started), "Traffic never started on both replicas"
            checks.wait_for(checks.replace(route | {"prefix": updated}))
            deadline = time.monotonic() + 4
            while time.monotonic() < deadline and not all((updated, 200) in seen for seen in observations):
                time.sleep(0.025)
        finally:
            stop.set()
        for future in futures:
            future.result()
    for seen in observations:
        assert {(original, 200), (updated, 404), (updated, 200)} <= seen
        assert {status for _, status in seen} <= {200, 404}
    checks.traffic(original, 404)
    print("A committed route edit activated on both replicas during live traffic. Observed statuses were 200 and 404.")


def metric(name, labels=()):
    _, body = expect(request(MANAGEMENT[0], "/actuator/prometheus"), 200, "gateway metrics")
    return sum(float(line.rsplit(" ", 1)[1]) for line in body.decode().splitlines()
               if line.startswith(name + "{") and all(label in line for label in labels))


def until(predicate, seconds, context):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if predicate():
            return
        time.sleep(0.025)
    raise AssertionError(context)


def request_faults():
    name = "gateflow_request_seconds_count"
    labels = ('route="catalog"', 'outcome="cancelled"')
    cancelled = metric(name, labels)
    connection = http.client.HTTPConnection("127.0.0.1", PORTS[0], timeout=4)
    try:
        connection.request("GET", "/api/catalog/slow")
        until(lambda: metric("gateflow_upstream_inflight") >= 1, 0.8, "Slow GET did not reach an upstream")
        connection.sock.shutdown(socket.SHUT_RDWR)
    finally:
        connection.close()
    until(lambda: metric("gateflow_upstream_inflight") == 0 and metric(name, labels) > cancelled,
          2, "Cancelled client did not release the attempt and record cancellation")
    expect(request(PORTS[0], "/api/catalog"), 200, "traffic after cancellation")
    print("Closing a live client socket released the upstream attempt, recorded cancellation, and left the gateway usable.")

    timeouts = ('outcome="upstream_timeout"',)
    previous = metric("gateflow_upstream_attempt_total", timeouts)
    expect(request(PORTS[0], "/api/orders/slow", method="POST",
                   headers={"X-API-Key": credentials()["api_key"], "Content-Type": "application/json"},
                   body=b'{"order":"audit-fixture"}'), 504, "bounded failing mutation")
    assert metric("gateflow_upstream_attempt_total", timeouts) == previous + 1
    assert metric("gateflow_upstream_inflight") == 0
    print("A valid POST received 504 from the deliberately slow fixture and added exactly one upstream timeout.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--request-faults-only", action="store_true")
    arguments = parser.parse_args()
    if not PROJECT.startswith("gateflow-audit-"):
        raise SystemExit("Use a dedicated gateflow-audit-* Compose project for this fault suite.")
    if not arguments.request_faults_only:
        checks = ControlChecks()
        try:
            isolated_upstream_failures(checks)
            gateway_recovery(checks)
            update_under_traffic(checks)
        finally:
            checks.clean()
    request_faults()
