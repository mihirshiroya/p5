package ai.cloudscale.agent;

import io.fabric8.kubernetes.api.model.autoscaling.v2.HorizontalPodAutoscalerBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.server.mock.EnableKubernetesMockClient;
import java.security.*;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@EnableKubernetesMockClient(crud = true)
class FloorControllerTest {
    KubernetesClient client;

    @Test void rejectsCrossClusterAndExpiredCommandsAndRestoresFloorWithoutControlPlane() throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var controller = new FloorController(client, "default", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
        var hpa = new HorizontalPodAutoscalerBuilder()
                .withNewMetadata().withNamespace("default").withName("orders")
                .addToAnnotations(FloorController.MANAGED, "true").endMetadata()
                .withNewSpec().withMinReplicas(3).withMaxReplicas(10)
                .withNewScaleTargetRef().withApiVersion("apps/v1").withKind("Deployment").withName("orders")
                .endScaleTargetRef().endSpec().build();
        var hpas = client.autoscaling().v2().horizontalPodAutoscalers().inNamespace("default");
        hpas.resource(hpa).create();
        var id = UUID.randomUUID().toString();
        var unsigned = new FloorController.Command(id, "default", "orders", "Deployment", 3, 5, 100, 600, "");
        var signature = Signature.getInstance("Ed25519");
        signature.initSign(keys.getPrivate());
        signature.update(unsigned.payload("example"));
        var command = new FloorController.Command(id, "default", "orders", "Deployment", 3, 5, 100, 600,
                Base64.getEncoder().encodeToString(signature.sign()));
        assertEquals("REJECTED", new FloorController(client, "", "").apply(command, "example", 5).status());
        assertEquals("REJECTED", controller.apply(command, "other", 5).status());
        assertEquals("REJECTED", controller.apply(command, "example", 101).status());
        assertEquals(3, hpas.withName("orders").get().getSpec().getMinReplicas());
        assertEquals("APPLIED", controller.apply(command, "example", 5).status());
        assertEquals("Previously handled", controller.apply(command, "example", 10).detail());
        assertEquals(5, hpas.withName("orders").get().getSpec().getMinReplicas());
        controller.reconcile("example", 250);
        assertEquals("readiness-timeout", hpas.withName("orders").get().getMetadata().getAnnotations().get(FloorController.BLOCK));
        controller.reconcile("example", 610);
        var restored = hpas.withName("orders").get();
        assertFalse(restored.getMetadata().getAnnotations().containsKey(FloorController.LEASE));
        assertEquals(3, restored.getSpec().getMinReplicas());
    }
}
