#!/bin/sh
set -eu

# Install as a root-owned, non-writable file at /opt/gateflow/automation/ssh-entry.
[ "$#" -eq 0 ] || exit 2
trap '' HUP
exec /usr/bin/python3 /opt/gateflow/automation/release.py \
    --repo /opt/gateflow/repo --state /opt/gateflow/state --ssh-command
