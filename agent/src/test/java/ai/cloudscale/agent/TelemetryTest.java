package ai.cloudscale.agent;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TelemetryTest {
    private List<Telemetry.Sample> samples(int replicas) throws IOException {
        var vector = ControlPlane.JSON.readTree("""
                {"status":"success","data":{"resultType":"vector","result":[
                  {"metric":{"namespace":"ns","pod":"pod-a","signal":"cpu"},"value":[0,"0.25"]},
                  {"metric":{"namespace":"ns","pod":"pod-a","signal":"memory"},"value":[0,"128"]},
                  {"metric":{"namespace":"ns","pod":"pod-b","signal":"cpu"},"value":[0,"0.75"]},
                  {"metric":{"namespace":"ns","pod":"pod-b","signal":"memory"},"value":[0,"256"]},
                  {"metric":{"namespace":"other","pod":"pod-a","signal":"cpu"},"value":[0,"999"]}
                ]}}
                """);
        var key = new Telemetry.Key("ns", "Deployment", "orders");
        var workload = new Inventory.Workload("ns", "orders", "Deployment", replicas, .5, 256, null, null, 4);
        return Telemetry.aggregate(vector, Instant.EPOCH, Map.of("ns/pod-a", key, "ns/pod-b", key), List.of(workload));
    }

    @Test void sumsDemandAcrossPodsWithoutCrossingNamespacesOrFillingMissingData() throws Exception {
        var sample = samples(2).getFirst();
        assertEquals(1, sample.cpu());
        assertEquals(384, sample.memory());
        assertNull(sample.rps());
        assertTrue(samples(3).isEmpty());
    }

    @Test void boundedBufferReplaysFailedBatchBeforeFurtherSamples() throws Exception {
        var subject = new Telemetry(java.net.URI.create("https://metrics"), null);
        var sample = samples(2).getFirst();
        subject.buffer(Collections.nCopies(20_500, sample));
        assertThrows(IOException.class, () -> subject.flush(_ -> { throw new IOException(); }));
        var sent = new ArrayList<Telemetry.Sample>();
        for (int i = 0; i < 11; i++) subject.flush(sent::addAll);
        assertEquals(20_000, sent.size());
    }
}
