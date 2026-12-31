package ai.cloudscale.agent;

import io.fabric8.kubernetes.api.model.*;
import io.fabric8.kubernetes.api.model.apps.*;
import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscaler;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.informers.SharedIndexInformer;
import java.util.*;

final class Inventory {
    record Resource(String namespace, String name) {
        static Resource of(HasMetadata value) {
            return new Resource(value.getMetadata().getNamespace(), value.getMetadata().getName());
        }
    }
    record Workload(String namespace, String name, String kind, int replicas,
                    double cpuRequest, double memoryRequest, Integer hpaMin, Integer hpaMax, int capacity) {}
    record Snapshot(List<Workload> workloads, Map<String, List<Resource>> inventory) {}

    private final SharedIndexInformer<Namespace> namespaces;
    private final SharedIndexInformer<Node> nodes;
    private final SharedIndexInformer<Service> services;
    final SharedIndexInformer<Pod> pods;
    final SharedIndexInformer<ReplicaSet> replicas;
    private final SharedIndexInformer<Deployment> deployments;
    private final SharedIndexInformer<StatefulSet> statefulSets;
    private final SharedIndexInformer<DaemonSet> daemonSets;
    private final SharedIndexInformer<HorizontalPodAutoscaler> hpas;

    Inventory(KubernetesClient client) {
        nodes = client.nodes().inform();
        namespaces = client.namespaces().inform();
        services = client.services().inAnyNamespace().inform();
        pods = client.pods().inAnyNamespace().inform();
        replicas = client.apps().replicaSets().inAnyNamespace().inform();
        deployments = client.apps().deployments().inAnyNamespace().inform();
        statefulSets = client.apps().statefulSets().inAnyNamespace().inform();
        daemonSets = client.apps().daemonSets().inAnyNamespace().inform();
        hpas = client.autoscaling().v2().horizontalPodAutoscalers().inAnyNamespace().inform();
    }

    private static List<Resource> resources(SharedIndexInformer<? extends HasMetadata> informer) {
        return informer.getStore().list().stream().map(Resource::of).toList();
    }

    Snapshot snapshot() {
        for (var watch : List.of(nodes, namespaces, services, pods, replicas, deployments, statefulSets, daemonSets, hpas)) {
            if (!watch.hasSynced() || !watch.isWatching()) throw new IllegalStateException("Inventory unavailable");
        }
        var free = freeCapacity(nodes.getStore().list(), pods.getStore().list());
        var workloads = new ArrayList<Workload>();
        for (var d : deployments.getStore().list()) {
            workloads.add(workload(d, d.getSpec().getTemplate(), d.getSpec().getReplicas(), free));
        }
        for (var s : statefulSets.getStore().list()) {
            workloads.add(workload(s, s.getSpec().getTemplate(), s.getSpec().getReplicas(), free));
        }
        for (var d : daemonSets.getStore().list()) {
            int count = d.getStatus() == null ? 0 : Objects.requireNonNullElse(d.getStatus().getDesiredNumberScheduled(), 0);
            workloads.add(workload(d, d.getSpec().getTemplate(), count, List.of()));
        }
        return new Snapshot(workloads, Map.of("nodes", resources(nodes), "namespaces", resources(namespaces),
                "pods", resources(pods), "services", resources(services), "hpas", resources(hpas)));
    }

    private Workload workload(HasMetadata resource, PodTemplateSpec template, Integer count, Collection<Budget> free) {
        var ref = Resource.of(resource);
        int replicas = Objects.requireNonNullElse(count, 1);
        var request = Budget.requests(template.getSpec());
        Integer min = null, max = null;
        for (var hpa : hpas.getStore().list()) {
            var target = hpa.getSpec().getScaleTargetRef();
            if (ref.namespace.equals(hpa.getMetadata().getNamespace()) &&
                    ref.name.equals(target.getName()) && resource.getKind().equals(target.getKind())) {
                min = Objects.requireNonNullElse(hpa.getSpec().getMinReplicas(), 1);
                max = hpa.getSpec().getMaxReplicas();
                break;
            }
        }
        int extra = free.stream().mapToInt(node -> node.fits(request)).sum();
        return new Workload(ref.namespace, ref.name, resource.getKind(), replicas,
                request.cpu, request.memory, min, max, replicas + extra);
    }

    record Budget(double cpu, double memory, int slots) {
        static Budget from(Map<String, Quantity> resources) {
            return new Budget(amount(resources, "cpu"), amount(resources, "memory") / 1048576,
                    (int) amount(resources, "pods"));
        }

        private static double amount(Map<String, Quantity> resources, String name) {
            return resources == null || resources.get(name) == null ? 0 : resources.get(name).getNumericalAmount().doubleValue();
        }

        static Budget requests(PodSpec pod) {
            double cpu = 0, memory = 0;
            for (var container : pod.getContainers()) {
                if (container.getResources() == null) continue;
                var req = from(container.getResources().getRequests());
                cpu += req.cpu;
                memory += req.memory;
            }
            return new Budget(cpu, memory, 1);
        }

        int fits(Budget request) {
            if (request.cpu <= 0 || request.memory <= 0) return 0;
            return Math.max(0, Math.min(slots, (int) Math.min(cpu / request.cpu, memory / request.memory)));
        }
    }

    // Per-node estimate; admission and placement constraints still belong to the scheduler.
    static Collection<Budget> freeCapacity(List<Node> nodes, List<Pod> pods) {
        var free = new HashMap<String, Budget>();
        for (var node : nodes) {
            if (node.getStatus() == null || Boolean.TRUE.equals(node.getSpec().getUnschedulable())
                    || node.getSpec().getTaints().stream().anyMatch(t -> !"PreferNoSchedule".equals(t.getEffect()))) continue;
            if (node.getStatus().getConditions().stream().anyMatch(c -> "Ready".equals(c.getType()) && "True".equals(c.getStatus()))) {
                free.put(node.getMetadata().getName(), Budget.from(node.getStatus().getAllocatable()));
            }
        }
        for (var pod : pods) {
            if (pod.getStatus() != null && ("Succeeded".equals(pod.getStatus().getPhase()) || "Failed".equals(pod.getStatus().getPhase()))) continue;
            var used = Budget.requests(pod.getSpec());
            free.computeIfPresent(pod.getSpec().getNodeName(), (_, node) ->
                    new Budget(node.cpu - used.cpu, node.memory - used.memory, node.slots - 1));
        }
        return free.values();
    }
}
