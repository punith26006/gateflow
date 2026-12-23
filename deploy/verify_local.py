"""Run the entire production-style stack on loopback with disposable credentials and TLS."""

import argparse
import json
import os
from pathlib import Path
import ssl
import subprocess

from bootstrap import bootstrap
from release import settings, switch_release
from smoke import expect, request, smoke


ROOT = Path(__file__).resolve().parents[1]
COMPONENTS = ("gateway", "edge", "python", "admin")


def verify(state, project, openssl, existing):
    if not project.startswith("gateflow-prod-test-") or not project.removeprefix("gateflow-prod-test-").isalnum():
        raise ValueError("Use a fresh gateflow-prod-test-* project")
    if not existing:
        bootstrap(state, "gateflow.test", True, openssl)
    config = settings(state / "deployment.env")
    if config["GATEFLOW_PUBLIC_BIND"] != "127.0.0.1" or config["GATEFLOW_PUBLIC_HOST"] != "gateflow.test":
        raise ValueError("Local verification requires a disposable loopback configuration")
    first, second = f"{project}-a", f"{project}-b"
    base = f"https://gateflow.test:{config['GATEFLOW_HTTPS_PORT']}"
    http_port = int(config["GATEFLOW_HTTP_PORT"])
    ca = str(state / "tls/fullchain.pem")

    def compose(tag, *args, capture=False):
        return subprocess.run(["docker", "compose", "-p", project, "--env-file", str(state / "deployment.env"),
                               "-f", str(ROOT / "deploy/compose.yaml"), *args], check=True,
                              env=os.environ | config | {"GATEFLOW_RELEASE": tag}, text=True,
                              stdout=subprocess.PIPE if capture else None).stdout

    shape = json.loads(compose(first, "config", "--format", "json", capture=True))
    public = {name for name, service in shape["services"].items() if service.get("ports")}
    assert public == {"edge", "admin"}
    assert all(port["host_ip"] == "127.0.0.1" for name in public for port in shape["services"][name]["ports"])
    assert all(shape["networks"][name]["internal"] for name in ("backend", "database", "monitoring", "gateway"))
    assert set(shape["services"]["edge"]["networks"]) == {"gateway", "ingress"}
    assert not any(key in shape["services"]["gateway-a"]["environment"] for key in (
        "GATEFLOW_API_KEY_SHA256", "GATEFLOW_JWT_SECRET_BASE64", "GATEFLOW_ADMIN_SHA256", "GATEFLOW_DB_PASSWORD"
    ))
    print("Compose isolates private services and mounts operator secrets as files.", flush=True)

    def activate(candidate):
        compose(candidate, "up", "-d", "--no-build", "--wait", "--wait-timeout", "120")
        if candidate == second:
            # The candidate serves traffic, but external trust verification fails and must trigger rollback.
            try:
                smoke(base, http_port, "127.0.0.1", None)
            except ssl.SSLCertVerificationError as failure:
                raise RuntimeError("Expected untrusted local candidate certificate") from failure
            raise AssertionError("A self-signed fixture was trusted by the system CA")
        smoke(base, http_port, "127.0.0.1", ca)

    try:
        compose(first, "build", "gateway-a", "edge", "public-status", "admin")
        activate(first)
        compose(first, "exec", "-T", "edge", "nginx", "-t")
        challenge = ".well-known/acme-challenge/gateflow-local-fixture"
        (state / "acme" / challenge).write_bytes(b"gateflow-acme-test\n")
        _, token = expect(200, request(f"http://gateflow.test:{http_port}/{challenge}", connect="127.0.0.1"),
                          "ACME webroot")
        assert token == b"gateflow-acme-test\n"
        print("The HTTP ACME challenge is served from the dedicated webroot.", flush=True)
        admin = f"http://127.0.0.1:{config['GATEFLOW_ADMIN_PORT']}"
        expect(200, request(admin + "/"), "private admin page")
        expect(401, request(admin + "/control/routes"), "private admin authentication")
        for component in COMPONENTS:
            subprocess.run(["docker", "tag", f"gateflow-production-{component}:{first}",
                            f"gateflow-production-{component}:{second}"], check=True)
        try:
            switch_release(second, first, activate, lambda ref: compose(ref, "stop"))
        except RuntimeError as failure:
            if not isinstance(failure.__cause__, RuntimeError) or not isinstance(failure.__cause__.__cause__, ssl.SSLCertVerificationError):
                raise
        else:
            raise AssertionError("The deployment should have failed trust verification")
        for name, component in (
            ("edge", "edge"), ("admin", "admin"), ("gateway-a", "gateway"), ("gateway-b", "gateway"),
            ("public-status", "python"), ("upstream-a", "python"), ("upstream-b", "python"),
        ):
            container = compose(first, "ps", "-q", name, capture=True).strip()
            image = subprocess.check_output(["docker", "inspect", "--format", "{{.Config.Image}}", container], text=True).strip()
            assert image == f"gateflow-production-{component}:{first}"
        print("Rollback restored the previous image tags and passed live HTTPS checks.", flush=True)
    finally:
        compose(first, "down", "--timeout", "10")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("state", type=Path)
    parser.add_argument("--project", default="gateflow-prod-test-local")
    parser.add_argument("--openssl", default="openssl")
    parser.add_argument("--existing", action="store_true", help="Use a prebuilt disposable fixture")
    args = parser.parse_args()
    verify(args.state.resolve(), args.project, args.openssl, args.existing)
