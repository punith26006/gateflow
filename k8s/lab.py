"""Install and verify GateFlow on an explicitly selected disposable kind cluster."""

import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import time


ROOT = Path(__file__).resolve().parents[1]
CHART = ROOT / "charts/gateflow"
RELEASE = "sde"
APP = "sde-gateflow"
NAMESPACE = "gateflow-lab"
GATEWAY = "app.kubernetes.io/instance=sde,app.kubernetes.io/component=gateway"
K6 = "grafana/k6:1.7.1@sha256:4fd3a694926b064d3491d9b02b01cde886583c4931f1223816e3d9a7bdfa7e0f"


def fixture_image():
    return "python:3.13-alpine@sha256:2dafa4c95926379dcc636436837cce19e084c7c42cf65f141e011529febca06e"


class Lab:
    def __init__(self, kubeconfig, helm, evidence):
        self.kubeconfig = str(kubeconfig.resolve())
        self.helm = str(helm)
        self.evidence = evidence.resolve()
        if not self.evidence.is_relative_to(ROOT / ".local"):
            raise ValueError("Use an ignored .local directory for disposable credentials and observations")
        self.evidence.mkdir(parents=True, exist_ok=True)
        self.kubectl = ["kubectl", "--kubeconfig", self.kubeconfig]
        self.context = self.run(*self.kubectl, "config", "current-context", capture=True).strip()
        if not self.context.startswith("kind-"):
            raise ValueError("The lab operates only on an explicitly supplied kind kubeconfig")

    @staticmethod
    def run(*args, stdin=None, capture=False):
        return subprocess.run(args, cwd=ROOT, text=True, input=stdin, check=True,
                              stdout=subprocess.PIPE if capture else None).stdout

    def kube(self, *args, namespace=NAMESPACE, stdin=None, capture=False):
        return self.run(*self.kubectl, "--context", self.context, "-n", namespace, *args,
                        stdin=stdin, capture=capture)

    def helm_run(self, *args):
        return self.run(self.helm, "--kubeconfig", self.kubeconfig, "--kube-context", self.context,
                        "-n", NAMESPACE, *args)

    def apply(self, document, namespace=NAMESPACE):
        self.kube("apply", "-f", "-", namespace=namespace, stdin=json.dumps(document))

    def credentials(self):
        path = self.evidence / "lab-credentials.json"
        if not path.exists():
            with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "w") as stream:
                json.dump({"api_key": secrets.token_urlsafe(32),
                           "jwt_secret": base64.b64encode(secrets.token_bytes(32)).decode(),
                           "grafana": secrets.token_urlsafe(32)}, stream)
        return json.loads(path.read_text())

    def install(self, metrics_manifest=None):
        self.apply({"apiVersion": "v1", "kind": "Namespace", "metadata": {"name": NAMESPACE}})
        if metrics_manifest:
            manifest = metrics_manifest.read_text(encoding="utf-8")
            patched, count = re.subn(r"(?m)^(\s*)- --metric-resolution=15s$",
                                     r"\1- --metric-resolution=15s\n\1- --kubelet-insecure-tls", manifest)
            if count != 1:
                raise RuntimeError("Unexpected Metrics Server manifest; use the documented pinned release")
            self.kube("apply", "-f", "-", namespace="kube-system", stdin=patched)
            self.kube("rollout", "status", "deployment/metrics-server", "--timeout=180s", namespace="kube-system")
        creds = self.credentials()
        self.apply({"apiVersion": "v1", "kind": "Secret", "metadata": {"name": "gateflow-credentials"},
                    "stringData": {"api-key-sha256": hashlib.sha256(creds["api_key"].encode()).hexdigest(),
                                   "jwt-secret-base64": creds["jwt_secret"], "grafana-admin-password": creds["grafana"]}})
        self.helm_run("upgrade", "--install", RELEASE, str(CHART), "-f", str(CHART / "profiles/development.yaml"),
                      "--wait", "--timeout", "6m")
        for name in ("allowed", "denied"):
            self.apply({"apiVersion": "v1", "kind": "Pod", "metadata": {"name": name, "labels": {"gateflow-access": "data" if name == "allowed" else "blocked"}},
                        "spec": {"automountServiceAccountToken": False, "containers": [{"name": "probe", "image": fixture_image(),
                            "command": ["sleep", "2147483647"], "securityContext": {"runAsUser": 10001, "allowPrivilegeEscalation": False,
                            "capabilities": {"drop": ["ALL"]}}}]}})
            self.kube("wait", "--for=condition=Ready", f"pod/{name}", "--timeout=120s")

    def read(self, resource, *args):
        return json.loads(self.kube("get", resource, *args, "-o", "json", capture=True))

    def ready_pods(self):
        return [item for item in self.read("pods", "-l", GATEWAY)["items"] if not item["metadata"].get("deletionTimestamp")
                and any(c["type"] == "Ready" and c["status"] == "True" for c in item["status"].get("conditions", []))]

    def probe(self, kind, pod="allowed", **kwargs):
        script = (ROOT / "k8s/probe.py").read_text(encoding="utf-8")
        payload = {"scenario": kind, "service": APP, **kwargs}
        return json.loads(self.kube("exec", "-i", pod, "--", "python", "-c", script,
                                    stdin=json.dumps(payload), capture=True))

    def quota(self):
        pods = self.ready_pods()
        if len(pods) < 2:
            raise RuntimeError("Need at least two Ready gateway pods for the shared budget proof")
        result = self.probe("quota", ips=[item["status"]["podIP"] for item in pods], jwt_secret=self.credentials()["jwt_secret"])
        if result["accepted"] != 12 or result["denied"] != result["requests"] - 12 or not result["retry_after"]:
            raise RuntimeError(f"Distributed quota invariant failed: {result}")
        print(json.dumps(result), flush=True)
        return result

    def verify(self, policy=True):
        observations = {"initial_quota": self.quota()}
        public = self.probe("boundary", adc=self.credentials()["api_key"])
        assert (public["valid"], public["invalid"], public["public"]) == (200, 401, 200)
        observations["authentication"] = {"valid": public["valid"], "invalid": public["invalid"]}
        if policy:
            assert public["management"] == 0
            assert self.probe("public", pod="denied")["status"] == 0
            observations["network"] = {"management": 0, "unlabeled_client": 0}
            print("NetworkPolicy allowed approved traffic and denied unsolicited data and metrics access.", flush=True)
        print("Valid/invalid API key checks passed.", flush=True)

        upstream = APP + "-upstream-a"
        start = time.monotonic()
        try:
            self.kube("scale", "deployment/" + upstream, "--replicas=0")
            self.await_state(lambda: not self.read("pods", "-l", "gateflow.io/backend=a")["items"], 75, "upstream A to stop")
            result = self.probe("survivor")
            assert result == {"statuses": [200] * 4, "upstreams": ["upstream-b"] * 4}
        finally:
            self.kube("scale", "deployment/" + upstream, "--replicas=1")
            self.kube("rollout", "status", "deployment/" + upstream, "--timeout=100s")
        observations["upstream_recovery_seconds"] = round(time.monotonic() - start, 3)

        pods = self.ready_pods()
        start = time.monotonic()
        self.kube("delete", "pod", pods[0]["metadata"]["name"], "--wait=false")
        service = self.probe("public")
        assert service["status"] == 200
        self.await_state(lambda: len(self.ready_pods()) >= 2, 100, "gateway replica replacement")
        observations["pod_recovery_seconds"] = round(time.monotonic() - start, 3)

        redis = APP + "-redis"
        pods = self.ready_pods()
        start = time.monotonic()
        try:
            self.kube("scale", "deployment/" + redis, "--replicas=0")
            self.await_state(lambda: not self.read("pods", "-l", "app.kubernetes.io/component=redis")["items"], 75,
                             "Redis to stop")
            outage = self.probe("outage", ips=[pod["status"]["podIP"] for pod in pods])
            assert outage["statuses"] == [503] * len(pods)
            self.await_state(lambda: not self.ready_pods(), 30, "Redis-dependent readiness to fail closed")
        finally:
            self.kube("scale", "deployment/" + redis, "--replicas=1")
            self.kube("rollout", "status", "deployment/" + redis, "--timeout=90s")
        self.await_state(lambda: len(self.ready_pods()) >= 2, 90, "gateway readiness after Redis restart")
        assert self.probe("public")["status"] == 200
        observations["redis_recovery_seconds"] = round(time.monotonic() - start, 3)
        self.save("functional.json", observations)
        print(json.dumps(observations), flush=True)

    def network(self):
        pods = self.ready_pods()
        assert len(pods) >= 2
        allowed = self.probe("policy", ips=[pod["status"]["podIP"] for pod in pods])
        denied = self.probe("public", pod="denied")
        assert allowed == {"pods": [200] * len(pods), "service": 200, "management": 0}
        assert denied["status"] == 0
        self.save("network.json", {"approved": allowed, "unapproved": denied})
        print(json.dumps({"approved": allowed, "unapproved": denied}), flush=True)

    def load(self, vus, seconds, roller, rate):
        job = f"traffic-{int(time.time())}"
        self.apply({"apiVersion": "v1", "kind": "ConfigMap", "metadata": {"name": "gateflow-k6"},
                    "data": {"load.js": (ROOT / "k8s/load.js").read_text(encoding="utf-8")}})
        self.apply({"apiVersion": "batch/v1", "kind": "Job", "metadata": {"name": job}, "spec": {
            "backoffLimit": 0, "activeDeadlineSeconds": seconds + 110, "template": {
                "metadata": {"labels": {"gateflow-access": "data"}}, "spec": {"restartPolicy": "Never",
                    "automountServiceAccountToken": False, "containers": [{"name": "k6", "image": K6,
                        "args": ["run", "/scripts/load.js"], "volumeMounts": [{"name": "script", "mountPath": "/scripts"}],
                        "env": [{"name": "GATEFLOW_URL", "value": f"http://{APP}:8080"},
                                {"name": "GATEFLOW_SECONDS", "value": str(seconds)},
                                {"name": "GATEFLOW_VUS", "value": str(vus)},
                                {"name": "GATEFLOW_RPS", "value": str(rate)}]}],
                    "volumes": [{"name": "script", "configMap": {"name": "gateflow-k6"}}]}}}})
        self.kube("wait", "--for=condition=Ready", "pod", "-l", f"job-name={job}", "--timeout=100s")
        started = time.monotonic()
        samples = []
        rollout = None
        rollout_ready = None
        while time.monotonic() - started < seconds + 90:
            hpa = self.read("hpa", APP).get("status", {})
            now = round(time.monotonic() - started, 2)
            ready = len(self.ready_pods())
            samples.append({"seconds": now, "ready": ready, "desired": hpa.get("desiredReplicas"),
                            "cpu": hpa.get("currentMetrics", [])})
            print(f"{now:.2f}s Ready={ready} desired={hpa.get('desiredReplicas')}", flush=True)
            if roller and rollout is None and now >= 20:
                self.kube("rollout", "restart", "deployment/" + APP)
                rollout = now
            if rollout is not None and rollout_ready is None:
                updated = self.read("deployment", APP)
                spec, status = updated["spec"], updated.get("status", {})
                if (status.get("observedGeneration") == updated["metadata"]["generation"]
                        and status.get("updatedReplicas") == status.get("availableReplicas") == spec.get("replicas")
                        and status.get("replicas") == spec.get("replicas")):
                    rollout_ready = now
            job_status = self.read("job", job).get("status", {})
            if job_status.get("succeeded") or job_status.get("failed"):
                break
            time.sleep(5)
        else:
            raise RuntimeError("Traffic Job did not finish")
        raw = self.kube("logs", "job/" + job, capture=True)
        matches = [line for line in raw.splitlines() if line.startswith('{"')]
        if len(matches) != 1:
            raise RuntimeError("k6 did not produce one JSON summary")
        self.save(f"{job}-summary.json", json.loads(matches[0]))
        observations = {"vus": vus, "rate": rate, "seconds": seconds, "replicas": samples,
                        "rollout_start": rollout, "rollout_ready": rollout_ready,
                        "job_succeeded": bool(job_status.get("succeeded"))}
        report = f"{job}-observations.json"
        self.save(report, observations)
        if not roller and len(self.ready_pods()) > 2:
            try:
                observations["quota_after_load"] = self.quota()
            except (RuntimeError, subprocess.CalledProcessError):
                observations["quota_after_load"] = "The shared-quota assertion did not pass on this sample"
            self.save(report, observations)
        try:
            self.await_state(lambda: len(self.ready_pods()) == 2, 120, "HPA scale down to two Ready replicas")
            down = round(time.monotonic() - started, 2)
        except RuntimeError:
            down = None
        observations["scale_down_at"] = down
        self.save(report, observations)
        print(f"Recorded {job}; scale-down={down}, rolling revision status={rollout_ready}.", flush=True)
        if not observations["job_succeeded"]:
            raise RuntimeError(f"The k6 Job failed its thresholds. Evidence retained as {report}.")

    @staticmethod
    def await_state(condition, seconds, label):
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            if condition():
                return
            time.sleep(2)
        raise RuntimeError(f"Timed out waiting for {label}")

    def save(self, filename, document):
        (self.evidence / filename).write_text(json.dumps(document, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kubeconfig", type=Path, required=True)
    parser.add_argument("--helm", default="helm")
    parser.add_argument("--evidence", type=Path, default=ROOT / ".local/kube-lab")
    parser.add_argument("--metrics-manifest", type=Path)
    parser.add_argument("--vus", type=int, default=40)
    parser.add_argument("--seconds", type=int, default=120)
    parser.add_argument("--rate", type=int, default=0, help="Optional fixed requests per second")
    parser.add_argument("--rollout", action="store_true")
    parser.add_argument("--without-network-policy", action="store_true",
                        help="Functional checks only on an isolated kind cluster without an enforcing CNI")
    parser.add_argument("action", choices=("install", "verify", "quota", "network", "load"))
    options = parser.parse_args()
    lab = Lab(options.kubeconfig, options.helm, options.evidence)
    if options.action == "install":
        lab.install(options.metrics_manifest)
    elif options.action == "verify":
        lab.verify(not options.without_network_policy)
    elif options.action == "quota":
        lab.quota()
    elif options.action == "network":
        lab.network()
    else:
        if not 1 <= options.vus <= 150 or not 20 <= options.seconds <= 300 or not 0 <= options.rate <= 200:
            parser.error("Local load supports 1–150 VUs and 20–300 seconds")
        lab.load(options.vus, options.seconds, options.rollout, options.rate)
