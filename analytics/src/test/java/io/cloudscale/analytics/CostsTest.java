package io.cloudscale.analytics;

import java.time.Instant;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CostsTest {
    @Test void reconcilesRequestedResourceCostsAndDoesNotFabricateSavingsOnShortWindows() {
        var data = IntStream.range(0, 60).mapToObj(i ->
                new Sample(Instant.ofEpochSecond(i * 60L), 1, 1024, 50, 2)).toList();
        var cost = Costs.estimate(data, 1, 1024, .04, .02);
        assertEquals(2, cost.hours());
        assertEquals(.08, cost.cpuCost());
        assertEquals(.04, cost.memoryCost());
        assertEquals(.12, cost.total(), 1e-9);
        assertEquals(.6, cost.suggestedCpu());
        assertEquals(615, cost.suggestedMemoryMiB());
        assertEquals(.12 - 2 * (.6 * .04 + 615.0 / 1024 * .02), cost.estimatedSavings(), 1e-9);
        assertEquals(0, Costs.estimate(data.subList(0, 30), 1, 1024, .04, .02).estimatedSavings());
        assertThrows(IllegalArgumentException.class, () -> Costs.estimate(data, 1, 1024, -.04, .02));
    }
}
