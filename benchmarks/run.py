"""Run the isolated k6 benchmark matrix using Docker Compose."""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import csv
import json
import os
from pathlib import Path
import platform
import re
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from demo.manage import ENV_FILE, credentials

TARGETS = {
    "direct": "upstream-a:8000",
    "single": "gateway-a:8080",
    "dual": "gateway-a:8080,gateway-b:8080",
}
POLICY_PATHS = {
    "direct": "/bench/cached/payload?fixture=1",
    "single": "/bench/cached/payload?fixture=1",
    "dual": "/bench/cached/payload?fixture=1",
    "sliding": "/bench-sliding/cached/payload?fixture=1",
    "least": "/bench-least/cached/payload?fixture=1",
    "cached": "/bench-cache/cached/payload?fixture=1",
}


def matrix(output, clients, warm, steady, repeats, resume, resume_image, policies):
    credentials()
    output.mkdir(parents=True, exist_ok=True)
    env = os.environ | {"GATEFLOW_BENCH_OUTPUT": str(output)}
    in_flight = int(env.get("GATEFLOW_BENCH_MAX_IN_FLIGHT", "64"))
    if not 1 <= in_flight <= 256:
        raise ValueError("GATEFLOW_BENCH_MAX_IN_FLIGHT must be between 1 and 256")
    command = ["docker", "compose", "--project-directory", str(ROOT), "--project-name", "gateflow-bench",
               "--env-file", str(ENV_FILE), "-f", "infra/compose.benchmark.yaml"]

    def compose(*args, **options):
        return subprocess.run(command + list(args), cwd=ROOT, env=env, check=True, **options)

    metadata_file = output / "environment.json"
    if resume:
        metadata = json.loads(metadata_file.read_text(encoding="utf-8"))
        if metadata.get("maxInFlightPerGateway", 64) != in_flight:
            raise ValueError("Resume requires the same gateway admission limit")
        image_id = metadata["gatewayImage"]
        if not re.fullmatch(r"sha256:[a-f0-9]{64}", image_id):
            raise ValueError("Invalid recorded gateway image ID")
        alias = f"gateflow-bench-source:{image_id[7:19]}"
        if resume_image:
            env["GATEFLOW_BENCH_IMAGE"] = resume_image
            metadata.setdefault("resumeGatewayImages", []).append(image_identifier(resume_image))
        else:
            env["GATEFLOW_BENCH_IMAGE"] = alias
        metadata.setdefault("resumeUtc", []).append(time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()))
        write_summary(output)
    else:
        if metadata_file.exists():
            raise FileExistsError(metadata_file)
        gateway_image = env.get("GATEFLOW_BENCH_IMAGE", "gateflow-local:0.1.0")
        image_id = image_identifier(gateway_image)
        alias = f"gateflow-bench-source:{image_id[7:19]}"
        subprocess.run(["docker", "image", "tag", gateway_image, alias], check=True)
        env["GATEFLOW_BENCH_IMAGE"] = alias
        metadata = {"platform": platform.platform(), "hostLogicalCpus": os.cpu_count(),
                "startedUtc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                "docker": subprocess.check_output(
                    ["docker", "info", "--format", "{{.ServerVersion}} CPUs={{.NCPU}} RAM={{.MemTotal}}"],
                    text=True).strip(),
                "k6Image": subprocess.check_output(
                    ["docker", "image", "inspect", "grafana/k6:1.7.1", "--format", "{{index .RepoDigests 0}}"],
                    text=True).strip(),
                "gatewayImage": image_id, "maxInFlightPerGateway": in_flight}
    metadata_file.write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
    try:
        compose("up", "-d", "--wait", "--wait-timeout", "90", "--no-build", "gateway-a", "gateway-b")
        for vus in clients:
            for repeat in range(1, repeats + 1):
                paths = POLICY_PATHS if policies else dict.fromkeys(TARGETS, "/bench?fixture=1")
                for topology, path in paths.items():
                    urls = TARGETS.get(topology, TARGETS["dual"])
                    name = f"{topology}-{vus:03d}vu-r{repeat}"
                    result = output / (name + ".json")
                    if result.exists():
                        expected = {"topology": topology, "vus": vus, "warmupSeconds": warm, "steadySeconds": steady}
                        measured = json.loads(result.read_text(encoding="utf-8"))["metadata"]
                        if (not resume or any(measured.get(field) != value for field, value in expected.items())
                                or measured.get("path", "/bench?fixture=1") != path):
                            raise ValueError(f"Existing result does not match the planned trial: {name}")
                        continue
                    print(f"Running {name} ({warm}s warm-up, {steady}s measured)", flush=True)
                    gateways = ["gateway-a"]
                    if topology == "direct":
                        gateways = []
                    elif topology != "single":
                        gateways.append("gateway-b")
                    before = {gateway: gateway_counters(compose, gateway) for gateway in gateways}
                    redis_before = redis_script_counters(compose) if gateways else None
                    with ThreadPoolExecutor(max_workers=1) as observer:
                        resources = observer.submit(sample_resources, warm + steady / 2) if steady >= 30 else None
                        compose("run", "--rm", "--no-deps", "-T",
                                "-e", f"VUS={vus}", "-e", f"TARGETS={urls}",
                                "-e", f"WARM_SECONDS={warm}", "-e", f"STEADY_SECONDS={steady}",
                                "-e", f"TOPOLOGY={topology}", "-e", f"BENCH_PATH={path}", "-e", f"RESULT_NAME={name}", "k6",
                                "run", "--quiet", "/scripts/run.js")
                        if resources:
                            (output / f"{name}.resources.json").write_text(
                                json.dumps(resources.result(), indent=2) + "\n", encoding="utf-8")
                    if gateways:
                        after = {gateway: gateway_counters(compose, gateway) for gateway in gateways}
                        changes = {gateway: dict(after[gateway] - before[gateway]) for gateway in gateways}
                        changes["redis"] = dict(redis_script_counters(compose) - redis_before)
                        (output / f"{name}.gateway.json").write_text(
                            json.dumps(changes, indent=2, sort_keys=True) + "\n", encoding="utf-8")
                    if not result.is_file():
                        raise RuntimeError(f"No raw summary for {name}")
                    write_summary(output)
    finally:
        compose("down")


def write_summary(output):
    fields = ["run", "topology", "vus", "requests", "successes", "429", "errors", "unclassified", "error_percent",
              "rps", "success_rps", "p50_ms", "p95_ms", "p99_ms", "success_p95_ms",
              "average_ms", "cache_hits", "http_503", "http_502", "http_504", "transport_errors"]
    with (output / "summary.csv").open("w", newline="", encoding="utf-8") as target:
        rows = csv.writer(target)
        rows.writerow(fields)
        for path in sorted(output.glob("*vu-r[0-9].json")):
            result = json.loads(path.read_text(encoding="utf-8"))
            meta, m = result["metadata"], result["metrics"]
            count, ok, limited, errors = (m[metric]["values"]["count"] for metric in
                                         ("steady_requests", "steady_successes", "steady_429", "steady_errors"))
            unclassified = count - ok - limited - errors
            if not count > 0 or not 0 <= unclassified <= meta["vus"]:
                raise ValueError(f"Inconsistent measurement counters in {path.name}")
            lat = m["steady_latency"]["values"]
            ok_lat = m.get("steady_success_latency", {}).get("values", {})
            rows.writerow([path.stem, meta["topology"], meta["vus"], count, ok, limited, errors, unclassified,
                           round(100 * errors / count, 3), round(count / meta["steadySeconds"], 2),
                           round(ok / meta["steadySeconds"], 2), round(lat["med"], 3),
                           round(lat["p(95)"], 3), round(lat["p(99)"], 3), ok_lat.get("p(95)"),
                           lat.get("avg"), m.get("steady_cache_hits", {}).get("values", {}).get("count"),
                           *(m.get(metric, {}).get("values", {}).get("count") for metric in
                             ("steady_503", "steady_502", "steady_504", "steady_transport_errors"))])


def gateway_counters(compose, gateway):
    snapshot = compose("exec", "-T", gateway, "curl", "-fsS", "--max-time", "5",
                       "http://127.0.0.1:9091/actuator/prometheus", capture_output=True, text=True).stdout
    counters = Counter()
    for line in snapshot.splitlines():
        if not line.startswith(("gateflow_request_seconds_count{", "gateflow_upstream_attempt_total{")):
            continue
        series, value = line.rsplit(maxsplit=1)
        labels = dict(re.findall(r'(\w+)="([^"]*)"', series))
        if "route" in labels:
            key = f'{labels["route"]}:{labels["outcome"]}'
        else:
            key = f'upstream:{labels["upstream"]}:{labels["outcome"]}'
        counters[key] += int(float(value))
    return counters


def redis_script_counters(compose):
    snapshot = compose("exec", "-T", "redis", "redis-cli", "INFO", "commandstats",
                       capture_output=True, text=True).stdout
    counters = Counter()
    for script, calls, usec in re.findall(r"^cmdstat_(eval|evalsha):calls=(\d+),usec=(\d+)", snapshot, re.MULTILINE):
        counters[f"{script}:calls"] = int(calls)
        counters[f"{script}:usec"] = int(usec)
    return counters


def sample_resources(delay):
    time.sleep(delay)
    try:
        output = subprocess.check_output(["docker", "stats", "--no-stream", "--format", "{{json .}}"],
                                         text=True, timeout=8)
        return [item for item in map(json.loads, output.splitlines()) if item["Name"].startswith("gateflow-bench-")]
    except (OSError, subprocess.SubprocessError, ValueError):
        return []


def image_identifier(reference):
    return subprocess.check_output(["docker", "image", "inspect", reference, "--format", "{{.Id}}"],
                                   text=True).strip()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--quick", action="store_true")
    parser.add_argument("--policies", action="store_true", help="Also compare sliding window, least connections, and cache")
    parser.add_argument("--vus", type=int, nargs="+", choices=[10, 50, 100], help="Choose virtual-user levels")
    parser.add_argument("--repeats", type=int, choices=range(1, 10), help="Repeat each trial this many times")
    parser.add_argument("--resume", action="store_true")
    parser.add_argument("--resume-image", help="Explicit replacement reference if the original image is unavailable")
    args = parser.parse_args()
    if args.resume_image and not args.resume:
        parser.error("--resume-image requires --resume")
    matrix(args.output.resolve(), args.vus or ([10] if args.quick or args.policies else [10, 50, 100]),
           2 if args.quick else 10, 3 if args.quick else 30, args.repeats or (1 if args.quick else 3),
           args.resume, args.resume_image, args.policies)
