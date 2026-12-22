#!/bin/sh
set -eu

# Run on the VM console, after allowing the operator's management network at the provider firewall.
if [ "$(id -u)" -ne 0 ] || [ "$#" -ne 2 ]; then
    printf 'Usage as root: sh deploy/ufw.sh --dry-run|--apply TRUSTED_SSH_CIDR\n' >&2
    exit 2
fi
case "$1" in
    --dry-run) dry=--dry-run ;;
    --apply) dry= ;;
    *) exit 2 ;;
esac
python3 - "$2" <<'PY'
import ipaddress
import sys
network = ipaddress.ip_network(sys.argv[1], strict=False)
if network.prefixlen == 0:
    raise SystemExit("Use a specific management CIDR, not the Internet")
PY
ufw $dry allow from "$2" to any port 22 proto tcp
ufw $dry allow 80/tcp
ufw $dry allow 443/tcp
ufw $dry default deny incoming
ufw $dry default allow outgoing
ufw $dry --force enable
