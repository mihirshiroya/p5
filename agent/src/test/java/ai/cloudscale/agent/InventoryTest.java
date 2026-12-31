package ai.cloudscale.agent;

import io.fabric8.kubernetes.api.model.Quantity;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@EnableKubernetesMockClient(crud = true)
class InventoryTest {
    KubernetesClient client;

    @Test void watchesInventoryWithoutExportingContainerConfiguration() throws Exception {
        var service = new DeploymentBuilder().withNewMetadata().withName("orders").withNamespace("default").endMetadata()
                .withNewSpec().withReplicas(3).withNewTemplate().withNewSpec()
                .addNewContainer().withName("app").withImage("example:v1")
                .addNewEnv().withName("private").withValue("redacted").endEnv()
                .withNewResources().addToRequests("cpu", new Quantity("500m"))
                .addToRequests("memory", new Quantity("256Mi")).endResources()
                .endContainer().endSpec().endTemplate().endSpec().build();
        client.apps().deployments().inNamespace("default").resource(service).create();
        var source = new Inventory(client);
        var snapshot = source.snapshot();
        assertEquals(List.of(new Inventory.Workload("default", "orders", "Deployment", 3, .5, 256, null, null, 3)),
                snapshot.workloads());
        assertFalse(ControlPlane.JSON.writeValueAsString(snapshot).contains("redacted"));
    }

    @Test void nodeEstimateRespectsAllResources() {
        var request = new Inventory.Budget(.5, 256, 1);
        assertEquals(1, new Inventory.Budget(1, 1024, 1).fits(request));
        assertEquals(0, new Inventory.Budget(.25, 1024, 5).fits(request));
        assertEquals(2, new Inventory.Budget(4, 512, 5).fits(request));
    }

    @Test void refusesCleartextEnrollment() {
        try (var http = HttpClient.newHttpClient()) {
            assertThrows(IllegalArgumentException.class,
                    () -> new ControlPlane(URI.create("http://api"), http, Path.of(".")));
        }
    }
}
