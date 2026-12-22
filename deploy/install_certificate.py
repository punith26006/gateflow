"""Install a host certificate and reload the running edge after a successful renewal."""

import argparse
import fcntl
import json
import os
from pathlib import Path
import subprocess

from release import DEPLOY_FAILURE, REVISION, HostRelease, settings


def install(state, lineage):
    if os.geteuid() != 0:
        raise PermissionError("Certificate installation needs root for Nginx key ownership")
    config = settings(state / "deployment.env")
    host = config["GATEFLOW_PUBLIC_HOST"]
    chain, key = (lineage / "fullchain.pem", lineage / "privkey.pem")
    for check in (("-checkend", "86400"), ("-checkhost", host)):
        subprocess.run(["openssl", "x509", "-in", str(chain), "-noout", *check], check=True)
    certificate_public_key = subprocess.check_output(["openssl", "x509", "-in", str(chain), "-pubkey", "-noout"])
    private_public_key = subprocess.check_output(["openssl", "pkey", "-in", str(key), "-pubout"])
    if certificate_public_key != private_public_key:
        raise ValueError("TLS certificate and private key do not match")

    manager = HostRelease(state, state)
    target = Path(config["GATEFLOW_TLS_DIR"])

    def replace(contents):
        for name, payload in contents.items():
            final = target / name
            pending = final.with_suffix(".pending")
            with os.fdopen(os.open(pending, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o640), "wb") as output:
                output.write(payload)
            os.chown(pending, 0, 101)
            os.replace(pending, final)

    with (state / "deploy.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        history = json.loads(manager.marker.read_text()) if manager.marker.exists() else {}
        current = history.get("current")
        if current and not REVISION.fullmatch(current):
            raise ValueError("Invalid active release record")
        new_files = {item.name: item.read_bytes() for item in (chain, key)}
        previous = {name: (target / name).read_bytes() for name in new_files if (target / name).exists()}
        try:
            replace(new_files)
            if current:
                manager.compose(current, "exec", "-T", "edge", "nginx", "-t")
                manager.compose(current, "exec", "-T", "edge", "nginx", "-s", "reload")
        except DEPLOY_FAILURE:
            replace(previous)
            raise


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("state", type=Path)
    parser.add_argument("lineage", type=Path)
    args = parser.parse_args()
    install(args.state.resolve(), args.lineage.resolve())
