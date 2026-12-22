"""Publish only fixed aggregate counts. The public web process has no Prometheus route."""

from datetime import datetime, timezone
import json
import os
from pathlib import Path
import time
from urllib.parse import urlencode
from urllib.request import urlopen


OUTPUT = Path("/out")
QUERIES = {
    "healthy_replicas": ('sum(up{job="gateflow"})', 2),
    "catalog_requests": ('sum(gateflow_request_seconds_count{route="catalog"})', 10**12),
    "open_circuits": ('count(gateflow_upstream_circuit_state == 1) or vector(0)', 4),
}


def sample(expression, limit):
    with urlopen("http://prometheus:9090/api/v1/query?" + urlencode({"query": expression}), timeout=2) as response:
        payload = json.load(response)
    values = payload["data"]["result"]
    if payload["status"] != "success" or len(values) != 1:
        return None
    value = float(values[0]["value"][1])
    return int(value) if value.is_integer() and 0 <= value <= limit else None


def snapshot():
    counts = {}
    for name, (expression, limit) in QUERIES.items():
        try:
            counts[name] = sample(expression, limit)
        except (OSError, ValueError, KeyError, TypeError, IndexError):
            counts[name] = None
    return {"updated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"), **counts}


if __name__ == "__main__":
    while True:
        pending = OUTPUT / "status.tmp"
        pending.write_text(json.dumps(snapshot()) + "\n", encoding="utf-8")
        os.replace(pending, OUTPUT / "status.json")
        time.sleep(5)
