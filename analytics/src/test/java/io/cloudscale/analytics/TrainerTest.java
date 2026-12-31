package io.cloudscale.analytics;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TrainerTest {
    @Test void nativeQuantilesValidationAndHumanPromotion() {
        var data = Scenarios.generate(Instant.EPOCH, 7 * 1440, "ramp", 40);
        var candidate = Trainer.train(data, "CPU", 15);
        assertEquals(4, candidate.folds());
        assertEquals(5760, candidate.metrics().windows());
        var shadow = Trainer.infer(candidate, data);
        assertTrue(shadow.p90() >= shadow.p50());
        var registry = new ModelRegistry("CPU", 15);
        assertFalse(registry.forecast(data).modelVersion().startsWith("xgb"));
        byte[] corrupted = candidate.artifact();
        corrupted[0] ^= 1;
        var bad = new Trainer.Candidate("CPU", 15, candidate.datasetVersion(), candidate.featureSchema(),
                corrupted, candidate.checksum(), candidate.metrics(), candidate.seasonalNaive(), 4);
        assertThrows(IllegalArgumentException.class, () -> registry.register(bad));

        // Isolate approval policy from actual model quality on this synthetic workload.
        var approvedFixture = new Trainer.Candidate("CPU", 15, candidate.datasetVersion(), candidate.featureSchema(),
                candidate.artifact(), candidate.checksum(), new Backtest.Metrics(5760, .1, .1, .1, .01, .9),
                new Backtest.Metrics(5760, .2, .2, .2, .02, .9), 4);
        registry.register(approvedFixture);
        String id = candidate.checksum();
        assertThrows(IllegalArgumentException.class, () -> registry.promote(id, "", 80, 0));
        assertThrows(IllegalArgumentException.class, () -> registry.promote(id, "alice", 150, 0));
        assertThrows(IllegalArgumentException.class, () -> registry.promote(id, "alice", 80, .051));
        registry.promote(id, "alice", 80, .03);
        assertEquals(1, registry.approvals().size());
        assertEquals(shadow.p50(), registry.forecast(data).p50());
        assertTrue(registry.versions().getFirst().champion());
        registry.rollback();
        assertEquals(Baselines.forecast(data, "CPU", 15), registry.forecast(data));
    }
}
