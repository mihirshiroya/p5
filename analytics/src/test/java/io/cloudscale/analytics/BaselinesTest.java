package io.cloudscale.analytics;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BaselinesTest {
    @Test void featuresNeverSeeFutureTargetsEvenAtMaximumHorizon() {
        var rows = Scenarios.generate(Instant.EPOCH, 1500, "burst", 36);
        for (int horizon : List.of(5, 60, 1440)) {
            assertArrayEquals(Features.at(rows, 99, "CPU", horizon),
                    Features.at(rows.subList(0, 100), 99, "CPU", horizon));
        }
    }

    @Test void rollingBacktestCannotLearnFromHoldout() {
        var data = new ArrayList<Sample>();
        for (int i = 0; i < 11; i++) {
            data.add(new Sample(Instant.ofEpochSecond(i * 60L), i == 10 ? 7 : 1, 0, 0, 2));
        }
        var result = Baselines.backtest(data, "CPU", 5);
        assertEquals(6, result.seasonalNaive().windows());
        assertEquals(1, result.seasonalNaive().mae());
        assertEquals(5d / 6, result.seasonalNaive().coverage());
        assertEquals(.9, result.seasonalNaive().pinball(), 1e-10);
        assertEquals(.5, result.seasonalNaive().wape());
        assertNull(Baselines.backtest(data, "RPS", 5).seasonalNaive().wape());
    }

    @Test void deterministicReplayAndColdRestartAfterGap() {
        var original = Scenarios.generate(Instant.EPOCH, 7 * 1440, "ramp", 19);
        var result = Baselines.forecast(original, "CPU", 15);
        assertEquals(result, Baselines.forecast(Scenarios.generate(Instant.EPOCH, 7 * 1440, "ramp", 19), "CPU", 15));
        assertFalse(result.coldStart());
        assertTrue(result.p90() >= result.p50() && result.windows() >= 4);
        var changed = new ArrayList<>(original);
        changed.remove(changed.size() - 2);
        var cold = Baselines.forecast(changed, "MEMORY", 15);
        assertTrue(cold.coldStart());
        assertEquals(0, cold.windows());
        assertEquals(original.getLast().memory(), cold.p50());
        assertNotEquals(result.datasetVersion(), cold.datasetVersion());
        assertThrows(IllegalArgumentException.class, () -> Baselines.forecast(original.reversed(), "CPU", 15));
        assertThrows(IllegalArgumentException.class, () -> Baselines.forecast(original, "CPU", 1441));
        assertThrows(IllegalArgumentException.class, () -> new Sample(Instant.EPOCH, Double.NaN, 0, 0, 1));
    }

    @Test void rollingCoverageScoresEveryMinuteAndMatchesBruteForceForLastOrigin() {
        var rows = new ArrayList<Sample>();
        for (int i = 0; i < 7 * 1440; i++) {
            double cpu = 1 + .5 * Math.sin(i * Math.PI / 15) + (i / 1440) * .001 * (i % 13);
            rows.add(new Sample(Instant.ofEpochSecond(i * 60L), cpu, 200, 200, 2));
        }
        var result = Baselines.forecast(rows, "CPU", 15);
        assertEquals(1440, result.windows());
        assertEquals("seasonal-naive-v1", result.modelVersion());
        var errors = new double[1440];
        for (int i = 0; i < errors.length; i++) {
            int at = rows.size() - 1 - i;
            errors[i] = rows.get(at).cpu() - rows.get(at - 1440).cpu();
        }
        java.util.Arrays.sort(errors);
        assertEquals(result.p50() + errors[1295], result.p90(), 1e-8);
    }

    @Test void scoresBeforeUpdatingBaseline() {
        var detector = new Ewma();
        for (int i = 0; i < 30; i++) assertEquals(0, detector.update(1));
        assertTrue(detector.update(4) > 5);
        assertTrue(detector.expected() < 1.1);
    }
}
