package io.cloudscale.analytics;

import java.time.Instant;
import java.util.List;
import java.util.function.IntToDoubleFunction;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DriftTest {
    private List<Sample> data(IntToDoubleFunction fn) {
        return IntStream.range(0, 2880).mapToObj(i -> new Sample(Instant.ofEpochSecond(i * 60L),
                fn.applyAsDouble(i), 300, 0, 2)).toList();
    }

    @Test void classifiesWorkloadsAndFlagsSustainedChanges() {
        var steady = Drift.inspect(data(i -> 1), "CPU");
        assertEquals("STEADY", steady.fingerprint());
        assertFalse(steady.retrainSuggested());
        assertEquals("PERIODIC", Drift.inspect(data(i -> 1 + .5 * Math.sin(i * Math.PI / 720)), "CPU").fingerprint());
        assertEquals("BATCH", Drift.inspect(data(i -> i % 60 < 5 ? 1 : 0), "CPU").fingerprint());
        var jump = Drift.inspect(data(i -> i < 1440 ? 1 : 2), "CPU");
        assertEquals("BURSTY", jump.fingerprint());
        assertTrue(jump.retrainSuggested());
        assertEquals(1, jump.meanShift());
        assertEquals(20, jump.standardizedShift());
        var cold = Drift.inspect(data(i -> 1).subList(0, 59), "CPU");
        assertEquals("UNKNOWN", cold.fingerprint());
        assertEquals(0, cold.referenceMinutes());
        assertFalse(cold.retrainSuggested());
    }
}
