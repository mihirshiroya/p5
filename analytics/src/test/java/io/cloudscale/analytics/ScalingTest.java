package io.cloudscale.analytics;

import java.time.Instant;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static io.cloudscale.analytics.Scaling.*;
import static org.junit.jupiter.api.Assertions.*;

class ScalingTest {
    private final Instant now = Instant.EPOCH;
    private final Policy policy = new Policy(1, 30, .6, .5, 350, 1, 4, "AUTOMATIC");
    private final Forecast cpu = forecast("CPU", 1.35);
    private final Forecast rps = forecast("RPS", 1400);

    private Forecast forecast(String target, double demand) {
        return new Forecast(target, 15, Forecast.unitFor(target), demand, demand,
                "test", "v1", "data", now, false, .9, 10);
    }

    @Test void exampleAndShadowGate() {
        for (int days : List.of(0, 13, 14, 15)) {
            var context = new Context(now, 3, 50, 50, true, false, false, null, 10, days, true);
            var decision = decide(policy, cpu, rps, context);
            assertEquals(5, decision.desired());
            assertTrue(decision.approvable());
            assertEquals(days >= 14, decision.automatic());
        }
    }

    @Test void failClosed() {
        for (var context : List.of(
                new Context(now.plusSeconds(120), 8, 30, 30, true, false, false, null, 10, 14, true),
                new Context(now, 8, 30, 30, false, false, false, null, 10, 14, true),
                new Context(now, 8, 30, 30, true, true, false, null, 10, 14, true),
                new Context(now, 8, 30, 30, true, false, true, null, 10, 14, true),
                new Context(now, 8, 30, 30, true, false, false, now.minusSeconds(299), 10, 14, true),
                new Context(now, 8, 30, 30, true, false, false, null, 9, 14, true))) {
            var decision = decide(policy, cpu, rps, context);
            assertFalse(decision.approvable());
            assertFalse(decision.automatic());
            assertEquals(8, decision.desired());
        }
        var cold = Scenarios.generate(now.minusSeconds(60), 2, "normal", 1);
        var healthy = new Context(now, 1, 10, 30, true, false, false, null, 10, 14, true);
        assertFalse(decide(policy, Baselines.forecast(cold, "CPU", 15),
                Baselines.forecast(cold, "RPS", 15), healthy).approvable());
        assertFalse(decide(policy, forecast("CPU", Double.NaN), rps, healthy).approvable());
    }

    @Test void boundedForRandomPoliciesAndWorkloads() {
        var random = new Random(365);
        for (int i = 0; i < 10000; i++) {
            int current = random.nextInt(1, 500);
            int capacity = random.nextInt(current, 520);
            int hpa = random.nextInt(current, 520);
            var policy = new Policy(random.nextInt(1, current + 1), random.nextInt(current, 520),
                    .6, .5, 350, 1, random.nextInt(1, 5), "RECOMMEND");
            var context = new Context(now, current, capacity, hpa, true, false, false, null, 10, 14, true);
            int desired = decide(policy, forecast("CPU", random.nextDouble(200)), rps, context).desired();
            assertTrue(desired >= policy.min() && desired <= policy.max());
            assertTrue(desired <= hpa && desired <= capacity);
            assertTrue(desired >= current - 1 && desired <= Math.min(current * 2, current + policy.stepUp()));
        }
    }
}
