package ai.cloudscale.agent;

import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import java.net.URI;
import java.nio.file.Path;

public final class Agent {
    public static void main(String[] args) throws Exception {
        var secret = Path.of("/etc/cloudscale");
        var state = Path.of("/var/lib/cloudscale");
        var endpoint = URI.create(System.getenv("CONTROL_PLANE"));
        try (var client = Transport.client(secret); var kube = new KubernetesClientBuilder().build()) {
            var control = new ControlPlane(endpoint, client, state);
            var inventory = new Inventory(kube);
            int delay = 5;
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    var snapshot = inventory.snapshot();
                    control.connect(secret);
                    control.send("heartbeat", snapshot);
                    delay = 5;
                    Thread.sleep(30_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (Exception failure) {
                    System.err.println("Heartbeat unavailable (" + failure.getClass().getSimpleName() + ")");
                    Thread.sleep(delay * 1000L);
                    delay = Math.min(60, delay * 2);
                }
            }
        }
    }
}
