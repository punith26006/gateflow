"""Create a fresh private deployment directory. Existing secrets are never overwritten."""

import argparse
import base64
import hashlib
import os
from pathlib import Path
import re
import secrets
import subprocess


DOMAIN = re.compile(r"(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")


def write_secret(path, value, shared=False):
    mode = 0o440 if shared else 0o600
    with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, mode), "w", encoding="ascii") as output:
        output.write(value)
    if shared and os.name != "nt" and os.geteuid() == 0:
        os.chown(path, 0, 10001)


def bootstrap(state, host, local_test, openssl):
    if not DOMAIN.fullmatch(host):
        raise ValueError("Use a lowercase DNS hostname with at least two labels")
    checkout = Path(__file__).resolve().parents[1]
    if ((checkout / ".git").exists() and state.is_relative_to(checkout)
            and not state.is_relative_to(checkout / ".local")):
        raise ValueError("Put credentials outside the checkout or under its ignored .local directory")
    if not local_test and (os.name == "nt" or os.geteuid() != 0):
        raise ValueError("Production setup needs root on the Linux VM for container secret ownership")
    state.mkdir(mode=0o700)
    secret_dir = state / "secrets"
    tls_dir = state / "tls"
    acme_dir = state / "acme"
    secret_dir.mkdir(mode=0o700)
    tls_dir.mkdir(mode=0o750)
    (acme_dir / ".well-known/acme-challenge").mkdir(parents=True)
    if not local_test:
        os.chown(tls_dir, 0, 101)

    api_key = secrets.token_urlsafe(32)
    administrator = secrets.token_urlsafe(32)
    for name, value in {
        "api_key_digest": hashlib.sha256(api_key.encode()).hexdigest(),
        "admin_digest": hashlib.sha256(administrator.encode()).hexdigest(),
        "jwt_secret": base64.b64encode(secrets.token_bytes(32)).decode(),
        "db_password": secrets.token_urlsafe(32),
    }.items():
        write_secret(secret_dir / name, value, shared=True)
    write_secret(secret_dir / "api_key", api_key)
    write_secret(secret_dir / "administrator", administrator)

    if local_test:
        subprocess.run([openssl, "req", "-x509", "-newkey", "rsa:2048", "-sha256", "-nodes", "-days", "2",
                        "-subj", f"/CN={host}", "-addext", f"subjectAltName=DNS:{host}",
                        "-keyout", str(tls_dir / "privkey.pem"), "-out", str(tls_dir / "fullchain.pem")],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if os.name != "nt":
            # Local fixtures are disposable. Compose bind mounts retain host ownership.
            for path in [tls_dir, tls_dir / "privkey.pem", *secret_dir.iterdir()]:
                if path.name not in {"api_key", "administrator"}:
                    path.chmod(0o755 if path.is_dir() else 0o444)

    settings = {
        "GATEFLOW_PUBLIC_HOST": host,
        "GATEFLOW_PUBLIC_BIND": "127.0.0.1" if local_test else "0.0.0.0",
        "GATEFLOW_HTTP_PORT": "18088" if local_test else "80",
        "GATEFLOW_HTTPS_PORT": "18443" if local_test else "443",
        "GATEFLOW_ADMIN_PORT": "13011" if local_test else "3001",
        "GATEFLOW_TLS_DIR": tls_dir.as_posix(),
        "GATEFLOW_SECRETS_DIR": secret_dir.as_posix(),
        "GATEFLOW_ACME_DIR": acme_dir.as_posix(),
    }
    if any(any(character in value for character in "'$\r\n") for value in settings.values()):
        raise ValueError("Deployment paths and settings cannot contain quotes, interpolation, or newlines")
    write_secret(state / "deployment.env", "".join(f"{name}='{value}'\n" for name, value in settings.items()))
    print("Created the deployment settings and credentials without printing them.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("state", type=Path)
    parser.add_argument("host")
    parser.add_argument("--local-test", action="store_true")
    parser.add_argument("--openssl", default="openssl")
    arguments = parser.parse_args()
    bootstrap(arguments.state.resolve(), arguments.host, arguments.local_test, arguments.openssl)
