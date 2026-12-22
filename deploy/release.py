"""Deploy or roll back a reviewed main commit on the Linux host."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess

from bootstrap import DOMAIN
from smoke import smoke


REVISION = re.compile(r"[0-9a-f]{40}")
DEPLOY_FAILURE = (OSError, RuntimeError, subprocess.CalledProcessError)


def run(*args, cwd=None, env=None, capture=False):
    return subprocess.run(args, cwd=cwd, env=env, check=True, text=True,
                          stdout=subprocess.PIPE if capture else None).stdout


def settings(path):
    values = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        item = re.fullmatch(r"(GATEFLOW_[A-Z0-9_]+)='([^']*)'", line)
        if not item:
            raise ValueError("Invalid deployment.env entry")
        name, value = item.groups()
        values[name] = value
    if not DOMAIN.fullmatch(values.get("GATEFLOW_PUBLIC_HOST", "")):
        raise ValueError("Invalid public hostname")
    for name in ("GATEFLOW_HTTP_PORT", "GATEFLOW_HTTPS_PORT", "GATEFLOW_ADMIN_PORT"):
        if not 1 <= int(values[name]) <= 65535:
            raise ValueError("Invalid deployment port")
    return values


def switch_release(candidate, current, activate, stop):
    try:
        activate(candidate)
    except Exception as original:
        if current:
            print("Release failed verification; restoring the previous release.", flush=True)
            activate(current)
        else:
            print("First release failed verification; stopping this stack and retaining its volumes.", flush=True)
            stop(candidate)
        raise RuntimeError(f"Release {candidate} failed") from original


class HostRelease:
    def __init__(self, repository, state):
        self.repository = repository
        self.state = state
        self.config = settings(state / "deployment.env")
        self.marker = state / "release.json"
        self.worktrees = state / "releases"
        self.worktrees.mkdir(mode=0o700, exist_ok=True)

    def compose(self, revision, *args):
        if not REVISION.fullmatch(revision):
            raise ValueError("Expected a full commit SHA")
        path = self.worktrees / revision / "deploy/compose.yaml"
        env = os.environ | self.config | {"GATEFLOW_RELEASE": revision}
        run("docker", "compose", "-p", "gateflow-production", "--env-file", str(self.state / "deployment.env"),
            "-f", str(path), *args, env=env)

    def prepare(self, revision):
        if not REVISION.fullmatch(revision):
            raise ValueError("Expected a full commit SHA")
        run("git", "fetch", "--no-tags", "origin", "refs/heads/main:refs/remotes/origin/main", cwd=self.repository)
        run("git", "merge-base", "--is-ancestor", revision, "refs/remotes/origin/main", cwd=self.repository)
        directory = self.worktrees / revision
        if not directory.exists():
            run("git", "worktree", "add", "--detach", str(directory), revision, cwd=self.repository)
        actual = run("git", "rev-parse", "HEAD", cwd=directory, capture=True).strip()
        changes = run("git", "status", "--porcelain", cwd=directory, capture=True).strip()
        if actual != revision or changes:
            raise RuntimeError("The release worktree differs from the reviewed revision")
        self.compose(revision, "config", "--quiet")
        self.compose(revision, "build", "gateway-a", "edge", "public-status", "admin")

    def activate(self, revision):
        self.compose(revision, "up", "-d", "--no-build", "--wait", "--wait-timeout", "120")
        host = self.config["GATEFLOW_PUBLIC_HOST"]
        smoke(f"https://{host}:{self.config['GATEFLOW_HTTPS_PORT']}", int(self.config["GATEFLOW_HTTP_PORT"]),
              "127.0.0.1", None)

    def change(self, revision=None):
        import fcntl

        with (self.state / "deploy.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            history = json.loads(self.marker.read_text()) if self.marker.exists() else {}
            current = history.get("current")
            target = revision or history.get("previous")
            if target is None:
                raise RuntimeError("No previous healthy release is recorded")
            if target == current:
                self.activate(target)
                return
            if revision:
                self.prepare(target)
            switch_release(target, current, self.activate, lambda ref: self.compose(ref, "stop"))
            next_marker = self.marker.with_suffix(".next")
            next_marker.write_text(json.dumps({"current": target, "previous": current}) + "\n")
            os.replace(next_marker, self.marker)
            print(f"Release {target} passed the HTTPS smoke checks.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True)
    parser.add_argument("--state", type=Path, required=True)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument("--apply", metavar="COMMIT_SHA")
    action.add_argument("--rollback", action="store_true")
    action.add_argument("--ssh-command", action="store_true")
    args = parser.parse_args()
    revision = args.apply
    if args.ssh_command:
        command = re.fullmatch(r"deploy ([0-9a-f]{40})", os.environ.get("SSH_ORIGINAL_COMMAND", ""))
        if command is None:
            parser.error("Only deploy followed by a full commit SHA is allowed through this SSH key")
        revision = command[1]
    HostRelease(args.repo.resolve(), args.state.resolve()).change(revision)
