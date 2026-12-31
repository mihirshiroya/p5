package ai.cloudscale.agent;

import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

public final class Agent {
    public static void main(String[] args) throws Exception {
        var secret = Path.of("/etc/cloudscale");
        var state = Path.of("/var/lib/cloudscale");
        var endpoint = URI.create(System.getenv("CONTROL_PLANE"));
        var prometheus = System.getenv("PROMETHEUS");
        try (var client = Transport.client(secret); var kube = new KubernetesClientBuilder().build();
             var metricsClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build()) {
            var control = new ControlPlane(endpoint, client, state);
            var inventory = new Inventory(kube);
            var floors = new FloorController(kube, System.getenv("WRITE_NAMESPACE"), System.getenv("SIGNING_KEY"));
            var metrics = prometheus == null || prometheus.isBlank() ? null : new Telemetry(URI.create(prometheus), metricsClient);
            int delay = 5;
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    var identity = control.connect(secret);
                    floors.reconcile(identity.clusterId(), Instant.now().getEpochSecond());
                    var snapshot = inventory.snapshot();
                    if (metrics != null) {
                        try {
                            metrics.collect(inventory, snapshot);
                        } catch (InterruptedException stop) {
                            throw stop;
                        } catch (Exception failure) {
                            System.err.println("Prometheus unavailable (" + failure.getClass().getSimpleName() + ")");
                        }
                    }
                    floors.report(control);
                    var reply = control.send("heartbeat", snapshot);
                    if (reply != null) floors.process(reply.path("commands"), identity.clusterId(), Instant.now().getEpochSecond());
                    floors.report(control);
                    if (metrics != null) metrics.flush(batch -> control.send("metrics", Map.of("samples", batch)));
                    delay = 5;
                    Thread.sleep(30_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    System.err.println("Upload unavailable (" + failure.getClass().getSimpleName() + ")");
                    Thread.sleep(delay * 1000L);
                    delay = Math.min(60, delay * 2);
                }
            }
        }
    }
}
