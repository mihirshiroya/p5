package io.cloudscale.analytics;

import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SimulatorTest {
    @Test void immutableReplayAnticipatesSecondPeakWithoutSeeingTheFuture() {
        var policy = new Policy(1, 5, .5, 1, 300, 0, 4, "OBSERVE");
        var samples = IntStream.range(0, 2880).mapToObj(i -> {
            int minute = i % 1440;
            return new Sample(Instant.ofEpochSecond(i * 60L), minute >= 60 && minute < 90 ? 2 : .4, 200, 0, 1);
        }).toList();
        var firstDay = Simulator.run(samples.subList(0, 1440), policy, 5);
        assertEquals(firstDay.get(1).replicaHours(), firstDay.get(2).replicaHours());
        var results = Simulator.run(samples, policy, 5);
        assertEquals(results, Simulator.run(List.copyOf(samples), policy, 5));
        assertEquals(0, results.getFirst().changes());
        assertEquals(48, results.getFirst().replicaHours());
        assertEquals(60, results.getFirst().minutesAboveTarget());
        assertTrue(results.getLast().minutesAboveTarget() < results.get(1).minutesAboveTarget());
        assertEquals(4, results.getLast().peakReplicas());
    }
}
