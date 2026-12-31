# CloudScale cluster agent

Run `./gradlew :agent:test :agent:installDist` with JDK 25. The agent runs a single outbound HTTPS client, watches core, apps/v1 and autoscaling/v2 inventory with Fabric8, and sends a fresh snapshot every 30 seconds. Only identifiers, workload counts, resource estimates and HPA bounds are exported. The capacity estimate counts schedulable node slots, CPU and memory requests and excludes hard taints. It cannot predict all scheduler placement constraints. A disconnected inventory watch suppresses heartbeats.

## Local cluster

From the repository root run `./agent/kind-demo` with Docker, kind, Helm and kubectl. It creates a dedicated kind cluster, installs Prometheus, applies a three-replica sample with an HPA, and loads the agent image. Kind needs cgroup delegation under rootless Docker. For reactive HPA tests also provision the Kubernetes resource metrics API and confirm `kubectl --context kind-cloudscale top pods` succeeds. Inspect the sample with

```sh
kubectl --context kind-cloudscale -n monitoring port-forward svc/prometheus-operated 9090:9090
# In another shell after several scrapes
curl -fsSG http://localhost:9090/api/v1/query --data-urlencode 'query=sum(rate(container_cpu_usage_seconds_total{namespace="default",pod=~"orders-.*",container="orders"}[2m]))'
```

## Connect

Provide an HTTPS control plane origin reachable from the cluster. Terminate mTLS at the ingress and require client certificates there. Generate a one-time enrollment token for this cluster and store it in a protected local file outside the checkout. Client keys must use unencrypted PKCS#8 PEM. Omit ca.crt for a publicly trusted server, and omit both tls files only for a development ingress using server-only TLS.

```sh
kubectl --context kind-cloudscale create namespace cloudscale
kubectl --context kind-cloudscale -n cloudscale create secret generic cloudscale-agent \
  --from-file=token=/secure/token --from-file=ca.crt=/secure/ca.crt \
  --from-file=tls.crt=/secure/client.crt --from-file=tls.key=/secure/client.key
helm upgrade --install cloudscale deploy/agent --kube-context kind-cloudscale -n cloudscale \
  --set-string endpoint=https://control.example \
  --set-string prometheus=http://prometheus-operated.monitoring.svc:9090
kubectl --context kind-cloudscale -n cloudscale rollout status deploy/cloudscale-agent
```

The chart needs a default storage class. The enrolled bearer credential is kept in a private file on the PVC and reused after restarts. Encrypt Secrets and persistent volumes at rest, restrict access to the namespace and restart the pod after certificate rotation. If the initial enrollment response is lost, revoke the registration and issue a fresh token. A successful rollout only confirms startup. Verify heartbeat and inventory at the control plane. For remote clusters publish the image to your registry and override `image` with an immutable reference.

## Telemetry

Set the optional `prometheus` chart value to a trusted in-cluster Prometheus origin. For production use HTTPS with a public or JVM-trusted certificate. The URL is operator-controlled, redirects are disabled and the control plane credentials are never sent to this endpoint. The collector resolves Kubernetes ownership through ReplicaSets, sums per-pod CPU cores and working memory in MiB, and skips incomplete minutes. Request throughput is optional and uses the Micrometer HTTP server counter. Other signals depend on kube-state-metrics and cAdvisor availability. During an upload outage the agent keeps up to 20,000 samples in memory in FIFO order, evicting oldest batches first. A process restart discards pending samples. Replays retain their original UTC minute.

## Optional HPA writes

Observe mode does not install any write grants. Only after a policy, trusted signer and an independent reactive HPA are working, set both `writer.namespace` and `writer.publicKey` (base64 DER SubjectPublicKeyInfo Ed25519) and annotate each eligible HPA with `cloudscale.ai/managed=true`. The agent switches to a separate service account allowed to patch HPAs in that single namespace. Use Kubernetes admission policy for field-level restrictions. Do not opt in GitOps-managed HPAs or KEDA workloads. Controller-owned HPAs are rejected.

The agent checks the signed command, cluster, namespace, target, expiry, current baseline, HPA maximum, and step limit. Writes use optimistic resource versions. On timeout it marks the HPA `cloudscale.ai/blocked` for operator review. Remove that annotation only after investigating. The lease is recorded with the HPA. When it expires the running agent restores the baseline if the managed floor still matches, even during a control plane outage. Keep the same identity and signing key through lease expiration. Before disabling writes, uninstalling the agent or rotating keys, verify all leases have expired and floors have been restored. A stopped or disconnected Kubernetes client cannot reconcile leases. Check active leases manually during agent outages. Pending reports and telemetry are volatile.
