# Deploy GateFlow on one Linux VM

The production profile is a separate Compose project. The existing `compose.yaml`, localhost demo credentials, source tree, and ports remain the development path. Use the cloud steps only after **December 24, 2026, 10:30 PM IST**, when the owner has verified student eligibility, available credit, and billing terms.

The production edge and administrator console use a pinned slim Nginx base with signed Alpine package updates applied at build time. The status writer and both demo upstreams share a non-root Python image with the standard library and no runtime package installer. The rehearsal checks image selection for these services across rollback. [Deployment evidence](evidence/DEPLOYMENT_PREP.md)

## VM and network

Start with an Ubuntu 24.04 LTS amd64 VM, **2 vCPUs, 4 GiB RAM, and 30 GiB SSD**. Allow **4 vCPUs, 8 GiB RAM, and 40 GiB SSD** when building on the VM frequently or adding sustained traffic. These are planning estimates. The Compose memory ceilings total about 2.3 GiB. They leave operating system headroom on a 4 GiB VM, while simultaneous Java and Node builds can require more. Reserve roughly 10 GiB for image layers and build cache, 5 GiB for PostgreSQL and its encrypted backups, and the remaining space for the OS, updates, and logs. Monitor disk use after each release. Redis is intentionally ephemeral and Prometheus retains a short, bounded in-memory history.

```mermaid
flowchart LR
    P[Public browser] -->|HTTPS 443| E[Nginx public edge]
    P -->|HTTP 80 redirect and ACME| E
    E -->|Read-only catalog| G[Two Java gateway replicas]
    E -->|Read safe aggregates| S[(Status snapshot)]
    M[SSH operator] -->|Tunnel to VM loopback| A[Private admin console]
    A --> G
    G --> R[(Redis private bridge)]
    G --> D[(PostgreSQL private bridge)]
    G --> U[Mock upstreams private bridge]
    V[Prometheus private bridge] --> G
    X[Snapshot writer] --> V
    X --> S
```

Use DigitalOcean or Azure according to the verified account terms. With DigitalOcean, attach one Cloud Firewall to the Droplet and check how disk, public IP, backups, transfer, and resources left in place are billed. With Azure, use a Network Security Group on the VM interface, verify the subscription spending limit is active, and check the separate meter for managed disk, public IP and data transfer. Keep DNS on a domain or subdomain already available to you. Check credit expiration, region, price, taxes, spending-limit behavior, and how to remove all billable resources. Proceed only when the expected out-of-pocket charge is zero. A budget alert alone does not cap spend. [Student Developer Pack](https://education.github.com/pack) · [DigitalOcean firewalls](https://docs.digitalocean.com/products/networking/firewalls/getting-started/quickstart/) · [Azure NSGs](https://learn.microsoft.com/en-us/azure/virtual-machines/network-overview) · [Azure spending limits](https://learn.microsoft.com/en-us/azure/billing/billing-spending-limit)

| Inbound boundary | Rule |
| --- | --- |
| HTTP and HTTPS | TCP 80/443 on the public IPv4 address for the redirect, ACME challenge and public demo |
| SSH | TCP 22 only from a trusted management CIDR or private tunnel |
| Everything else | Default deny at the provider, with management services unpublished in Compose |

### Provider-specific setup

- **DigitalOcean.** Use an Ubuntu amd64 Droplet with an SSH key and attach the Cloud Firewall directly or by a dedicated tag. Check that the suggested SSH rule is narrowed to the operator CIDR before continuing. The repository's DigitalOcean Terraform is a separately validated infrastructure option. [DigitalOcean firewall setup](https://docs.digitalocean.com/products/networking/firewalls/getting-started/quickstart/)
- **Azure.** Use an Ubuntu amd64 VM in its own resource group with a VNet, subnet, and NIC NSG. Configure an approved public IPv4 address, add the same three inbound allow rules, and confirm the effective NSG rules on the NIC. Use the Ubuntu Compose steps below. The repository has no Azure Terraform configuration. [Azure Ubuntu VM setup](https://learn.microsoft.com/en-us/azure/virtual-machines/linux/quick-create-portal?tabs=ubuntu) · [Azure virtual networks and NSGs](https://learn.microsoft.com/en-us/azure/virtual-machines/linux/tutorial-virtual-network)

Both paths use the same images, loopback tunnel, Nginx configuration and public certificate verification. Confirm that the VNet or VPC CIDR does not overlap the Compose database subnet. Provider account terms, firewall enforcement, DNS and public certificate issuance remain launch-time checks.

Publish only the IPv4 `A` record initially. Add `AAAA` only after deliberately configuring and externally verifying IPv6. Keep Docker packet filtering enabled. Docker port publishing has its own forwarding rules, so use the provider firewall in addition to UFW. Only the edge binds a public address. The administrative console binds VM loopback, and Redis, PostgreSQL, both direct gateway listeners and Prometheus have no host mappings. Grafana is omitted from the public VM profile. [Docker firewall behavior](https://docs.docker.com/engine/network/packet-filtering-firewalls/)

## First deployment

1. After cost approval, create the VM with SSH key authentication. Apply the provider firewall before adding public DNS. Confirm a secondary SSH session or provider console works before tightening the host firewall. Install [Docker Engine and Compose](https://docs.docker.com/engine/install/ubuntu/), `git`, `python3`, `openssl`, `ufw`, and [Certbot](https://certbot.eff.org/instructions). Do not place the application secrets on GitHub or in the checkout.
2. Replace the example DNS name and SSH CIDR below. Clone your reviewed repository after this deployment profile has been approved for publication. Select the full SHA of the public `main` commit that contains it. Root owns the checkout, release worktrees and deployment state.

```bash
DEMO_HOST=demo.example.com
ADMIN_CIDR=203.0.113.24/32
sudo install -d -m 0755 /opt/gateflow
sudo git clone --branch main https://github.com/punith26006/gateflow.git /opt/gateflow/repo
sudo sh /opt/gateflow/repo/deploy/ufw.sh --dry-run "$ADMIN_CIDR"
sudo sh /opt/gateflow/repo/deploy/ufw.sh --apply "$ADMIN_CIDR"
sudo python3 /opt/gateflow/repo/deploy/bootstrap.py /opt/gateflow/state "$DEMO_HOST"
```

3. Point the `A` record at the VM and confirm it resolves from outside the VM. With TCP 80 free, obtain the initial certificate using standalone mode. Certificate and key copies are maintained in the private deployment state, and the Nginx container reads them with group 101.

```bash
sudo certbot certonly --standalone -d "$DEMO_HOST"
sudo python3 /opt/gateflow/repo/deploy/install_certificate.py \
  /opt/gateflow/state "/etc/letsencrypt/live/$DEMO_HOST"
```

4. Prepare the release, start Compose and run the HTTPS smoke before recording it as active. Use the approved SHA in place of the placeholder. For later upgrades use the same command with a new reviewed SHA.

```bash
REVIEWED_SHA='<40-character reviewed main commit SHA>'
sudo python3 /opt/gateflow/repo/deploy/release.py \
  --repo /opt/gateflow/repo --state /opt/gateflow/state --apply "$REVIEWED_SHA"
```

5. Transition future renewals to the running Nginx ACME webroot. Install a root-owned deploy hook for this certificate only, then dry-run renewal. Keep Certbot's packaged timer enabled.

```bash
sudo certbot reconfigure --cert-name "$DEMO_HOST" --webroot -w /opt/gateflow/state/acme
sudo tee /etc/letsencrypt/renewal-hooks/deploy/gateflow >/dev/null <<'SH'
#!/bin/sh
set -eu
case "${RENEWED_LINEAGE:-}" in
  /etc/letsencrypt/live/demo.example.com)
    exec /usr/bin/python3 /opt/gateflow/repo/deploy/install_certificate.py /opt/gateflow/state "$RENEWED_LINEAGE"
    ;;
esac
SH
# Set the real certificate lineage in the hook before enabling it.
sudo chmod 0755 /etc/letsencrypt/renewal-hooks/deploy/gateflow
sudo certbot renew --cert-name "$DEMO_HOST" --dry-run
```

6. Verify from a separate network, without using a certificate bypass. Open the dashboard and check that it shows live aggregate data. Run the smoke script from a trusted copy of the repository. Check the provider firewall from the console, retain evidence of the exposed ports and rule assignments, and record the actual URL in `STATUS.md` only after these checks succeed.

```bash
python3 deploy/smoke.py "https://$DEMO_HOST"
```

## Secrets and private administration

`bootstrap.py` places one-time generated credentials and configuration under the private state directory. Compose mounts only the needed secret files. Spring Boot uses `configtree:` and PostgreSQL uses `POSTGRES_PASSWORD_FILE`. The raw API key and administrator token stay outside the containers. Application digests, signing material, database password and TLS keys never enter the workflow environment or image layers. Compose file mounts retain host ownership, so bootstrap assigns gateway-readable files group 10001 and the certificate installer sets group 101 for Nginx. Use an encrypted off-host backup for the state and database. If the database password must rotate, change the PostgreSQL role password and synchronize its secret file before recreating both gateways. Changing `POSTGRES_PASSWORD_FILE` by itself does not update an initialized database. [Docker Compose secrets](https://docs.docker.com/compose/how-tos/use-secrets/)

Open the authenticated administrator console with your operator SSH key. Enter the administrator token in the browser from the host's private credential store. Do not paste the token into a recorded terminal or command history. Use a second management tunnel or VM shell for private metrics when needed.

```bash
ssh -N -L 127.0.0.1:13001:127.0.0.1:3001 "operator@$DEMO_HOST"
```

Then open [127.0.0.1:13001](http://127.0.0.1:13001). The public dashboard has no administrator controls. Nginx serves static UI and aggregate JSON and forwards only the exact catalog route. The status writer can query private Prometheus, and the edge receives only a read-only file volume. Redis and PostgreSQL have no public sockets.

## CI/CD

The deployment workflow runs a disposable Compose preflight on a standard GitHub-hosted Linux runner. The VM job needs a successful preflight of the same `main` SHA, an explicit `deploy_vm` input, the repository variable `GATEFLOW_DEPLOY_ENABLED=true`, and the `gateflow-production` GitHub environment. Configure that environment for `main` with required review. Set its `GATEFLOW_DEPLOY_HOST` and `GATEFLOW_DEPLOY_USER` variables and its `GATEFLOW_DEPLOY_SSH_KEY` and `GATEFLOW_DEPLOY_KNOWN_HOSTS` secrets. Verify the VM host key from the provider console before storing it. No deploy key or host metadata is required for ordinary CI. [GitHub deployment environments](https://docs.github.com/en/actions/concepts/workflows-and-actions/deployment-environments)

Use a dedicated `gateflow-deploy` SSH account with an automation key separate from the operator key. The forced command accepts only `deploy` followed by a full SHA and checks that the commit belongs to `origin/main`. Keep `GATEFLOW_DEPLOY_ENABLED` off until this boundary is installed and tested.

```bash
sudo install -d -m 0755 /opt/gateflow/automation
sudo install -m 0644 /opt/gateflow/repo/deploy/{bootstrap,release,smoke}.py /opt/gateflow/automation/
sudo install -m 0755 /opt/gateflow/repo/deploy/ssh-entry.sh /opt/gateflow/automation/ssh-entry
sudo visudo -f /etc/sudoers.d/gateflow-deploy
```

Use this sudoers entry and keep both the entry and automation directory root-owned. The empty argument rule limits sudo to the exact wrapper with no arguments.

```sudoers
Defaults!/opt/gateflow/automation/ssh-entry env_keep += "SSH_ORIGINAL_COMMAND"
gateflow-deploy ALL=(root) NOPASSWD: /opt/gateflow/automation/ssh-entry ""
```

Install the automation public key under that account with the prefix `restrict,command="/usr/bin/sudo -n /opt/gateflow/automation/ssh-entry"`. Disable password authentication and avoid granting the account a second unrestricted SSH key or Docker group membership. Before arming the workflow, verify the automation key cannot run a command such as `id` and that the trusted operator key still works.

Allow the runner to reach SSH only through approved private connectivity or a controlled, allowlisted egress address. Standard GitHub-hosted runner addresses change. If your account cannot provide that access without extra cost, keep the workflow deploy job disabled and apply the SHA manually over the operator SSH session. This preserves the same preflight, release and rollback procedure without opening SSH to the Internet.

## Rollback and rehearsal

Each release builds a set of images tagged by the Git SHA before replacing containers. A failed readiness or HTTPS smoke restores the previous healthy release. A failed first release stops the project and retains the volumes. The deployment lock serializes updates. Keep the current and previous worktrees and images. Before schema changes, take a PostgreSQL logical backup and test restore separately. Image rollback assumes schema compatibility and preserves the database and secrets. Avoid volume removal and global Docker pruning during recovery. A single VM can briefly interrupt service during an update.

For a host-side logical backup, run the following in a trusted root shell. Copy the resulting file into encrypted backup storage and test its restore against a disposable database.

```bash
cd /opt/gateflow/state
umask 077
export GATEFLOW_RELEASE=$(python3 -c 'import json; print(json.load(open("release.json"))["current"])')
docker compose -p gateflow-production --env-file deployment.env \
  -f "releases/$GATEFLOW_RELEASE/deploy/compose.yaml" \
  exec -T postgres pg_dump -U gateflow -Fc gateflow > "gateflow-$(date -u +%Y%m%dT%H%M%SZ).dump"
```

Use this command to roll back to the previous verified image tags.

```bash
sudo python3 /opt/gateflow/repo/deploy/release.py \
  --repo /opt/gateflow/repo --state /opt/gateflow/state --rollback
```

For a zero-cost local rehearsal, run `python deploy/verify_local.py .local/production-rehearsal --project gateflow-prod-test-review`. It creates fresh credentials, uses a disposable certificate with verified trust for the dedicated hostname, checks the public and private boundaries, and restores the prior image tags after a deliberate trust failure. It removes only its isolated containers and networks. On Windows, pass `--openssl` with the path to your existing OpenSSL executable if it is unavailable on `PATH`. Leave the regular development profile running independently.
