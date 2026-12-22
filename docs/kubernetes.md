# GateFlow on Kubernetes

The Helm chart packages the existing Java data plane. The Compose profiles remain the path for the full PostgreSQL and React administration demo. The Kubernetes development profile runs two gateway replicas initially, one ephemeral Redis quota authority, two mock upstreams, private Prometheus and private Grafana. Kubernetes Secrets are created separately and never rendered into the chart.

```mermaid
flowchart LR
    C[Approved client pod] --> S[ClusterIP service]
    S --> G[Gateway Deployment]
    G --> R[(Redis shared quota)]
    G --> U[Approved upstreams]
    M[Metrics Server] --> H[CPU HPA]
    H --> G
    P[Prometheus] --> G
    B[Private Grafana] --> P
```

## Local kind

Run these commands from the repository root using Docker Linux containers, kind 0.33.0, kubectl within one minor version of the server, Helm 3.22.2, and Python. Keep the kubeconfig and test credentials in `.local`.

```powershell
kind create cluster --name gateflow-sde --kubeconfig .local/kubeconfig --image kindest/node:v1.36.4@sha256:099e049362a1526b2db71494e1947aae99bd16290d7c895f2b7ea312e3cbfaed
docker build --target production -t gateflow-gateway:kind .
docker build -f k8s/upstream.Dockerfile -t gateflow-upstream:kind .
kind load docker-image gateflow-gateway:kind gateflow-upstream:kind --name gateflow-sde
Invoke-WebRequest https://github.com/kubernetes-sigs/metrics-server/releases/download/v0.9.2/components.yaml -OutFile .local/metrics-server.yaml
python k8s/lab.py --kubeconfig .local/kubeconfig --metrics-manifest .local/metrics-server.yaml install
python k8s/lab.py --kubeconfig .local/kubeconfig verify
kubectl --kubeconfig .local/kubeconfig -n gateflow-lab top pods
python k8s/monitor.py --kubeconfig .local/kubeconfig
python k8s/lab.py --kubeconfig .local/kubeconfig --vus 40 --seconds 115 --rollout load
python k8s/lab.py --kubeconfig .local/kubeconfig --vus 24 --rate 15 --seconds 155 --rollout load
```

Use `--config k8s/kind-cgroup-v1.yaml` only on an existing cgroup v1 local host. It allows that disposable node to boot without changing host settings. The lab adds `--kubelet-insecure-tls` for the local self-signed kubelet serving certificate. Use the cluster's supported authenticated Metrics API path in staging and production. [kind configuration](https://kind.sigs.k8s.io/docs/user/configuration/) · [Kubernetes cgroup compatibility](https://www.kubernetes.dev/resources/keps/5573/) · [Metrics Server](https://github.com/kubernetes-sigs/metrics-server)

If the default kind network controller logs an nftables error, use a fresh isolated cluster with `k8s/kind-calico.yaml` and a Calico release supported for your Kubernetes version. The tested alternative used Calico 3.33.1, `calico.yaml`, and `FELIX_IPTABLESBACKEND=Legacy` on the disposable Calico DaemonSet to match this host's legacy iptables path. Apply Calico to that empty cluster and wait for it before loading images or installing the release. Run `python k8s/lab.py --kubeconfig .local/kubeconfig network` to test policy independently of burst load. On an isolated host without a working policy engine, `--without-network-policy` explicitly excludes policy assertions from the application-only proof. Keep policies enabled for any shared environment. [Calico on kind](https://docs.tigera.io/calico/latest/getting-started/kubernetes/kind)

```powershell
kind create cluster --name gateflow-calico --config k8s/kind-calico.yaml --kubeconfig .local/calico-kubeconfig --image kindest/node:v1.36.4@sha256:099e049362a1526b2db71494e1947aae99bd16290d7c895f2b7ea312e3cbfaed
Invoke-WebRequest https://raw.githubusercontent.com/projectcalico/calico/v3.33.1/manifests/calico.yaml -OutFile .local/calico.yaml
kubectl --kubeconfig .local/calico-kubeconfig apply --server-side -f .local/calico.yaml
kubectl --kubeconfig .local/calico-kubeconfig -n kube-system set env daemonset/calico-node FELIX_IPTABLESBACKEND=Legacy
kubectl --kubeconfig .local/calico-kubeconfig -n kube-system rollout status daemonset/calico-node --timeout=210s
kind load docker-image gateflow-gateway:kind gateflow-upstream:kind --name gateflow-calico
python k8s/lab.py --kubeconfig .local/calico-kubeconfig --evidence .local/kube-calico install
python k8s/lab.py --kubeconfig .local/calico-kubeconfig --evidence .local/kube-calico network
```

For local inspection, forward Grafana on loopback using `kubectl --kubeconfig .local/kubeconfig -n gateflow-lab port-forward svc/sde-gateflow-grafana 13000:3000`. The generated Grafana admin password is recorded in `.local/kube-lab/lab-credentials.json`. Avoid sharing that file or the kubeconfig. When finished, `kind delete cluster --name gateflow-sde --kubeconfig .local/kubeconfig` removes that lab cluster.

## Profiles and rollout

| Profile | Capacity and endpoints |
| --- | --- |
| Development | HPA 2–4, small CPU request and short stabilization for a visible local experiment |
| Staging | HPA 2–5 with larger resources. Replace bundled endpoints if connecting to a staging service. |
| Production | HPA 3–8. Supply a reviewed image, authenticated TLS Redis, both upstream origins, a namespace Secret, and explicit network policy egress. |

The gateway is ready only when its quota dependency is usable. Startup and liveness use process health. Rolling updates allow one surge pod and zero unavailable pods, while a five-second `preStop` allows endpoint changes to propagate before Spring's graceful shutdown. The 30-second termination budget includes both steps. The PDB limits voluntary evictions separately from Deployment rollout settings. Node failure, consumer-side errors, or a quota outage are separate failure modes. [Container lifecycle](https://kubernetes.io/docs/concepts/containers/container-lifecycle-hooks/) · [Horizontal Pod Autoscaling](https://kubernetes.io/docs/tasks/run-application/horizontal-pod-autoscale/)

Pass secrets by `existingSecret` with `api-key-sha256`, `jwt-secret-base64`, and `grafana-admin-password` when monitoring is enabled. External Redis authentication uses `redis-password`. Optional control-plane mode requires `admin-sha256`, `database-password`, the R2DBC URI and Prometheus URL. Chart values contain endpoints and references. Restart pods after rotating an environment-based Secret. External endpoints usually require explicit IP and port egress entries. Restrict permissions to create pods with the trusted client label. Optional Ingress requires an installed controller, an existing TLS Secret, and the controller's namespace and label in the allowlist. The only chart Ingress path is `/api/catalog`. It is disabled by default.

Use the same kubeconfig and namespace for `helm upgrade --install`, `helm history sde`, and `helm rollback sde REVISION --wait`. Inspect rollout status and run the smoke suite after either upgrade or rollback. Keep the Redis authority and quota namespace common across replicas and revisions. The bundled Redis is ephemeral. Its restart resets quota independently of a gateway rollout.

## DigitalOcean validation only

`infra/terraform/digitalocean` defines a private VPC, fixed DOKS worker count, and a restricted control-plane firewall. It does not configure an operator's account, DNS, ingress, databases or a real deployment. `terraform fmt -check`, `terraform init -backend=false -input=false` and `terraform validate` are the offline-account checks. Keep Terraform state and account credentials private. After explicit authorization and benefit verification, choose the exact approved worker SKU, count, region and Kubernetes version. DOKS workers, load balancers and other services can incur separate charges. No account plan or apply is part of local verification. [DigitalOcean Terraform resource](https://docs.digitalocean.com/reference/terraform/reference/resources/kubernetes_cluster/)
