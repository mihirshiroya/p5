package io.cloudscale.analytics;

import java.time.Instant;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnomaliesTest {
    @Test void oneFindingForAPersistentSpikeAndOneForGrowth() {
        var samples = IntStream.range(0, 90).mapToObj(i ->
                new Sample(Instant.ofEpochSecond(i * 60L), i < 80 ? 1 : 8, 100 + i, 100, 3)).toList();
        var findings = Anomalies.detect(samples);
        assertEquals(findings, Anomalies.detect(samples));
        assertEquals(1, findings.stream().filter(f -> f.metric().equals("CPU")).count());
        assertTrue(findings.stream().anyMatch(f -> f.summary().contains("possible leak")));
        assertEquals(10, Anomalies.burnRate(.999, 10, 1000), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> Anomalies.burnRate(.999, 2, 1));
    }
}
