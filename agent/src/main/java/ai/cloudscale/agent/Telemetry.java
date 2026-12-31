package ai.cloudscale.agent;

import com.fasterxml.jackson.databind.JsonNode;
import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.api.model.OwnerReference;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

final class Telemetry {
    record Sample(String namespace, String name, String kind, String at, double cpu,
                  double memory, Double rps, int replicas, Map<String, Double> extra) {}
    record Key(String namespace, String kind, String name) {}
    private final URI endpoint;
    private final HttpClient client;
    private final ArrayDeque<List<Sample>> queue = new ArrayDeque<>();
    private Instant lastMinute;
    private static final int BUFFER = 20000;
    private int size;

    Telemetry(URI endpoint, HttpClient client) {
        if (!Set.of("https", "http").contains(endpoint.getScheme()) || endpoint.getUserInfo() != null
                || endpoint.getHost() == null || endpoint.getRawQuery() != null || endpoint.getRawFragment() != null) {
            throw new IllegalArgumentException("Invalid operator-supplied Prometheus URI");
        }
        this.endpoint = endpoint;
        this.client = client;
    }

    private static String query() {
        var rates = Map.ofEntries(
                Map.entry("cpu", "rate(container_cpu_usage_seconds_total{container!=\"\",container!=\"POD\"}[2m])"),
                Map.entry("memory", "container_memory_working_set_bytes{container!=\"\",container!=\"POD\"} / 1048576"),
                Map.entry("diskBytes", "container_fs_usage_bytes{container!=\"\",container!=\"POD\"}"),
                Map.entry("diskReadBps", "rate(container_fs_reads_bytes_total[2m])"),
                Map.entry("diskWriteBps", "rate(container_fs_writes_bytes_total[2m])"),
                Map.entry("receiveBps", "rate(container_network_receive_bytes_total[2m])"),
                Map.entry("transmitBps", "rate(container_network_transmit_bytes_total[2m])"),
                Map.entry("restarts", "kube_pod_container_status_restarts_total"),
                Map.entry("throttledSecondsPerSecond", "rate(container_cpu_cfs_throttled_seconds_total[2m])"),
                Map.entry("pending", "kube_pod_status_phase{phase=\"Pending\"}"),
                Map.entry("cpuLimitCores", "kube_pod_container_resource_limits{resource=\"cpu\"}"),
                Map.entry("memoryLimitBytes", "kube_pod_container_resource_limits{resource=\"memory\"}"),
                Map.entry("rps", "rate(http_server_requests_seconds_count[2m])"));
        return rates.entrySet().stream().map(e -> "label_replace(sum by(namespace,pod)(" + e.getValue()
                + "), \"signal\", \"" + e.getKey() + "\", \"pod\", \".+\")").collect(Collectors.joining(" or "));
    }

    private static OwnerReference controller(HasMetadata object) {
        if (object == null) return null;
        return object.getMetadata().getOwnerReferences().stream().filter(r -> Boolean.TRUE.equals(r.getController()))
                .findFirst().orElse(null);
    }

    private static Map<String, Key> owners(Inventory source) {
        var owners = new HashMap<String, Key>();
        for (var pod : source.pods.getStore().list()) {
            var ns = pod.getMetadata().getNamespace();
            var ref = controller(pod);
            if (ref != null && "ReplicaSet".equals(ref.getKind())) {
                ref = controller(source.replicas.getStore().getByKey(ns + "/" + ref.getName()));
            }
            if (ref != null) owners.put(ns + "/" + pod.getMetadata().getName(), new Key(ns, ref.getKind(), ref.getName()));
        }
        return owners;
    }

    static List<Sample> aggregate(JsonNode response, Instant at, Map<String, Key> owners, List<Inventory.Workload> workloads)
            throws IOException {
        var data = response.path("data");
        if (!"success".equals(response.path("status").asText()) || !"vector".equals(data.path("resultType").asText())) {
            throw new IOException("Prometheus query failed");
        }
        var totals = new HashMap<Key, Map<String, Double>>();
        var coverage = new HashMap<Key, Set<String>>();
        var pods = new HashMap<Key, Set<String>>();
        for (var row : data.path("result")) {
            var metric = row.path("metric");
            var pod = metric.path("namespace").asText() + "/" + metric.path("pod").asText();
            var key = owners.get(pod);
            if (key == null) continue;
            var value = row.path("value").path(1).asDouble(Double.NaN);
            if (value < 0 || !Double.isFinite(value)) continue;
            var signal = metric.path("signal").asText();
            totals.computeIfAbsent(key, _ -> new HashMap<>()).merge(signal, value, Double::sum);
            if (signal.equals("cpu") || signal.equals("memory")) {
                pods.computeIfAbsent(key, _ -> new HashSet<>()).add(pod);
                coverage.computeIfAbsent(key, _ -> new HashSet<>()).add(pod + "/" + signal);
            }
        }
        var result = new ArrayList<Sample>();
        for (var w : workloads) {
            var key = new Key(w.namespace(), w.kind(), w.name());
            var signals = totals.get(key);
            if (signals == null || w.replicas() == 0 || pods.getOrDefault(key, Set.of()).size() != w.replicas() ||
                    coverage.getOrDefault(key, Set.of()).size() != 2 * w.replicas()) continue;
            var cpu = signals.remove("cpu");
            var memory = signals.remove("memory");
            if (cpu == null || memory == null) continue;
            result.add(new Sample(w.namespace(), w.name(), w.kind(), at.toString(), cpu, memory,
                    signals.remove("rps"), w.replicas(), signals));
        }
        return result;
    }

    void collect(Inventory source, Inventory.Snapshot snapshot) throws Exception {
        var at = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        if (at.equals(lastMinute)) return;
        var form = "time=" + at.getEpochSecond() + "&query=" + URLEncoder.encode(query(), StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(endpoint.resolve("/api/v1/query"))
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .header("Content-Type", "application/x-www-form-urlencoded").timeout(Duration.ofSeconds(8)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) throw new IOException("Prometheus HTTP " + response.statusCode());
        var samples = aggregate(ControlPlane.JSON.readTree(response.body()), at, owners(source), snapshot.workloads());
        if (samples.isEmpty()) return;
        buffer(samples);
        lastMinute = at;
    }

    void buffer(List<Sample> samples) {
        for (int offset = 0; offset < samples.size(); offset += 500) {
            var batch = List.copyOf(samples.subList(offset, Math.min(offset + 500, samples.size())));
            while (size + batch.size() > BUFFER) {
                size -= queue.removeFirst().size();
                System.err.println("Telemetry buffer full, evicted oldest batch");
            }
            queue.addLast(batch);
            size += batch.size();
        }
    }

    @FunctionalInterface interface Sender { void send(List<Sample> batch) throws Exception; }

    void flush(Sender sender) throws Exception {
        for (int i = 0; i < 4 && !queue.isEmpty(); i++) {
            sender.send(queue.element());
            size -= queue.removeFirst().size();
        }
    }
}
