"""Verify private Prometheus scrape discovery and the provisioned Grafana dashboard in kind."""

import argparse
import base64
import json
from pathlib import Path
import socket
import subprocess
from urllib.parse import urlencode
from urllib.request import Request, urlopen

from lab import APP, Lab, NAMESPACE, ROOT


def monitor(lab):
    def value(expression):
        query = urlencode({"query": expression})
        address = f"/api/v1/namespaces/{NAMESPACE}/services/{APP}-prometheus:http/proxy/api/v1/query?{query}"
        samples = json.loads(lab.kube("get", "--raw", address, capture=True))["data"]["result"]
        return int(float(samples[0]["value"][1])) if len(samples) == 1 else 0

    targets = value('sum(up{job="gateflow"})')
    cpu_series = value('count(process_cpu_time_ns_total{job="gateflow"})')
    if targets < 2 or cpu_series < 2:
        raise RuntimeError("Expected at least two gateway targets in Prometheus")
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    command = [*lab.kubectl, "--context", lab.context, "-n", NAMESPACE, "port-forward", "svc/" + APP + "-grafana",
               f"{port}:3000", "--address=127.0.0.1"]
    forward = subprocess.Popen(command, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    def listening():
        try:
            with socket.create_connection(("127.0.0.1", port), timeout=1):
                return True
        except OSError:
            return False

    password = lab.credentials()["grafana"]
    header = "Basic " + base64.b64encode(f"admin:{password}".encode()).decode()

    def grafana(route):
        request = Request(f"http://127.0.0.1:{port}{route}", headers={"Authorization": header})
        with urlopen(request, timeout=6) as response:
            return json.load(response)

    try:
        lab.await_state(listening, 20, "private Grafana port-forward")
        panels = grafana("/api/dashboards/uid/gateflow-kubernetes")["dashboard"]["panels"]
        datasource = grafana("/api/datasources/uid/gateflow/health")["status"]
        assert len(panels) >= 5 and datasource == "OK"
        assert any("process_cpu_time_ns_total" in target.get("expr", "")
                   for panel in panels for target in panel.get("targets", []))
    finally:
        forward.terminate()
        forward.wait(timeout=10)
    results = {"prometheus_up": targets, "process_cpu_series": cpu_series,
               "grafana_panels": len(panels), "datasource_health": datasource}
    lab.save("monitoring.json", results)
    print(json.dumps(results), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kubeconfig", type=Path, required=True)
    parser.add_argument("--evidence", type=Path, default=ROOT / ".local/kube-lab")
    options = parser.parse_args()
    monitor(Lab(options.kubeconfig, "helm", options.evidence))
