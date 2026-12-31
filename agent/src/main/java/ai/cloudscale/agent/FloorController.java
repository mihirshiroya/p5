package ai.cloudscale.agent;

import com.fasterxml.jackson.databind.JsonNode;
import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscaler;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.dsl.base.PatchContext;
import io.fabric8.kubernetes.client.dsl.base.PatchType;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/** Only raises explicitly managed HPA floors. Annotations persist leases across restarts. */
final class FloorController {
    static final String MANAGED = "cloudscale.ai/managed";
    static final String LEASE = "cloudscale.ai/lease";
    static final String PREVIOUS = "cloudscale.ai/last-action";
    static final String BLOCK = "cloudscale.ai/blocked";
    private final KubernetesClient kube;
    private final PublicKey key;
    private final String namespace;
    private final Queue<Result> pending = new ArrayDeque<>();

    record Result(String id, String status, String detail) {}
    record Command(String id, String namespace, String name, String kind, int baseline, int desired,
                   long expiresAt, long leaseUntil, String signature) {
        byte[] payload(String cluster) {
            return String.join("\n", cluster, id, namespace, name, kind,
                    Integer.toString(baseline), Integer.toString(desired),
                    Long.toString(expiresAt), Long.toString(leaseUntil)).getBytes(StandardCharsets.UTF_8);
        }

        boolean authentic(String cluster, PublicKey key) throws GeneralSecurityException {
            if (!UUID.fromString(id).toString().equals(id) || !namespace.matches("[a-z0-9-]+")
                    || !name.matches("[a-z0-9.-]+") || !Set.of("Deployment", "StatefulSet").contains(kind)) return false;
            var verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(payload(cluster));
            return verifier.verify(Base64.getDecoder().decode(signature));
        }
    }

    record Lease(Command command, long appliedAt, String status) {}

    FloorController(KubernetesClient kube, String namespace, String encodedKey) throws GeneralSecurityException {
        this.kube = kube;
        this.namespace = namespace;
        this.key = namespace == null || namespace.isBlank() ? null :
                KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(encodedKey)));
    }

    private void enqueue(Result result) {
        if (!pending.contains(result) && pending.size() < 1000) pending.add(result);
    }

    void report(ControlPlane control) throws Exception {
        for (int n = 0; n < 20 && !pending.isEmpty(); n++) {
            control.send("result", pending.element());
            pending.remove();
        }
    }

    void process(JsonNode commands, String cluster, long now) {
        for (var node : commands) {
            try {
                var command = ControlPlane.JSON.treeToValue(node, Command.class);
                enqueue(apply(command, cluster, now));
            } catch (Exception invalid) {
                enqueue(new Result(node.path("id").asText(), "FAILED", "Command or Kubernetes request failed"));
            }
        }
    }

    private boolean targets(HorizontalPodAutoscaler hpa, Command command) {
        var ref = hpa.getSpec().getScaleTargetRef();
        return command.kind.equals(ref.getKind()) && command.name.equals(ref.getName())
                && "apps/v1".equals(ref.getApiVersion()) && command.namespace.equals(hpa.getMetadata().getNamespace());
    }

    Result apply(Command c, String cluster, long now) throws Exception {
        if (key == null || !namespace.equals(c.namespace) || !c.authentic(cluster, key)
                || c.expiresAt <= now || c.leaseUntil <= c.expiresAt || c.leaseUntil > now + 86400
                || c.baseline <= 0 || c.desired <= c.baseline || c.desired > c.baseline + Math.min(c.baseline, 4)) {
            return new Result(c.id, "REJECTED", "Signature, namespace, time or bounds check failed");
        }
        var matches = kube.autoscaling().v2().horizontalPodAutoscalers().inNamespace(namespace).list()
                .getItems().stream().filter(hpa -> targets(hpa, c)).toList();
        if (matches.size() != 1) return new Result(c.id, "REJECTED", "Expected a single HPA");
        var hpa = matches.getFirst();
        var annotations = hpa.getMetadata().getAnnotations();
        if (c.id.equals(annotations.get(PREVIOUS))) {
            return new Result(c.id, annotations.containsKey(LEASE) ? "APPLIED" : "RESTORED", "Previously handled");
        }
        if (!"true".equals(annotations.get(MANAGED)) || annotations.containsKey(LEASE) || annotations.containsKey(BLOCK)
                || !hpa.getMetadata().getOwnerReferences().isEmpty()
                || Objects.requireNonNullElse(hpa.getSpec().getMinReplicas(), 1) != c.baseline
                || hpa.getSpec().getMaxReplicas() < c.desired) {
            return new Result(c.id, "REJECTED", "HPA unmanaged, controlled, blocked, leased or changed");
        }
        patch(hpa, c.desired, Map.of(PREVIOUS, c.id, LEASE, ControlPlane.JSON.writeValueAsString(new Lease(c, now, "APPLIED"))));
        return new Result(c.id, "APPLIED", "Predictive floor raised");
    }

    private void patch(HorizontalPodAutoscaler hpa, int floor, Map<String, String> changes) throws Exception {
        var body = new ArrayList<Map<String, Object>>();
        body.add(Map.of("op", "test", "path", "/metadata/resourceVersion", "value", hpa.getMetadata().getResourceVersion()));
        body.add(Map.of("op", "add", "path", "/spec/minReplicas", "value", floor));
        changes.forEach((name, value) -> {
            var path = "/metadata/annotations/" + name.replace("/", "~1");
            if (value == null) body.add(Map.of("op", "remove", "path", path));
            else body.add(Map.of("op", "add", "path", path, "value", value));
        });
        kube.autoscaling().v2().horizontalPodAutoscalers().inNamespace(namespace).withName(hpa.getMetadata().getName())
                .patch(PatchContext.of(PatchType.JSON), ControlPlane.JSON.writeValueAsString(body));
    }

    // Independent of the control plane connection. Never overwrite a manual floor change.
    void reconcile(String cluster, long now) {
        if (key == null) return;
        for (var hpa : kube.autoscaling().v2().horizontalPodAutoscalers().inNamespace(namespace).list().getItems()) {
            var annotations = hpa.getMetadata().getAnnotations();
            if (!annotations.containsKey(LEASE)) continue;
            try {
                var lease = ControlPlane.JSON.readValue(annotations.get(LEASE), Lease.class);
                var command = lease.command;
                if (!command.authentic(cluster, key) || !targets(hpa, command)
                        || !command.id.equals(annotations.get(PREVIOUS))
                        || !Objects.equals(hpa.getSpec().getMinReplicas(), command.desired)) continue;
                if (now >= command.leaseUntil) {
                    var changes = new HashMap<String, String>();
                    changes.put(LEASE, null);
                    patch(hpa, command.baseline, changes);
                    enqueue(new Result(command.id, "RESTORED", "Lease expired, HPA baseline restored"));
                } else if (lease.status.equals("APPLIED")) {
                    var status = hpa.getStatus();
                    boolean ready = status != null && Objects.requireNonNullElse(status.getCurrentReplicas(), 0) >= command.desired
                            && readyPods(command) >= command.desired;
                    if (!ready && now < lease.appliedAt + 180) continue;
                    String outcome = ready ? "VERIFIED" : "FAILED";
                    var changes = new HashMap<String, String>();
                    changes.put(LEASE, ControlPlane.JSON.writeValueAsString(new Lease(command, lease.appliedAt, outcome)));
                    if (!ready) changes.put(BLOCK, "readiness-timeout");
                    patch(hpa, command.desired, changes);
                    enqueue(new Result(command.id, outcome, ready ? "Pods ready" : "Readiness timeout, workload blocked"));
                }
            } catch (Exception invalid) {
                System.err.println("Could not reconcile HPA lease, will retry");
            }
        }
    }

    private int readyPods(Command c) {
        if ("Deployment".equals(c.kind)) {
            var status = kube.apps().deployments().inNamespace(namespace).withName(c.name).get().getStatus();
            return status == null ? 0 : Objects.requireNonNullElse(status.getReadyReplicas(), 0);
        }
        var status = kube.apps().statefulSets().inNamespace(namespace).withName(c.name).get().getStatus();
        return status == null ? 0 : Objects.requireNonNullElse(status.getReadyReplicas(), 0);
    }
}
