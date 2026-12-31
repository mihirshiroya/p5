package io.cloudscale.analytics;

import java.util.List;

/** Pure minute-step replay. No agent, persistence or command dependency. */
public final class Simulator {
    private Simulator() {}

    public record Result(String strategy, double replicaHours, int minutesAboveTarget, int changes, int peakReplicas) {}

    public static List<Result> run(List<Sample> input, Policy policy, int horizonMinutes) {
        Dataset.horizon(horizonMinutes);
        var rows = Dataset.recent(input);
        if (rows.size() != input.size()) throw new IllegalArgumentException("Simulation requires contiguous minutes");
        return List.of(replay(rows, policy, 0, "FIXED"),
                replay(rows, policy, 0, "HPA"), replay(rows, policy, horizonMinutes, "PREDICTIVE"));
    }

    private static Result replay(List<Sample> rows, Policy policy, int horizon, String strategy) {
        int ready = Math.clamp(rows.getFirst().replicas(), policy.min(), policy.max());
        int peak = ready, above = 0, changes = 0, lowMinutes = 0;
        long readyMinutes = 0;
        long elapsed = Long.MAX_VALUE;
        for (int i = 0; i < rows.size(); i++) {
            int needed = demand(rows.get(i), policy);
            if (needed > ready) above++;
            peak = Math.max(peak, ready);
            readyMinutes += ready;
            if (strategy.equals("FIXED") || i == rows.size() - 1) continue;

            // Predictive floor uses the corresponding minute from yesterday when available.
            // Both policies use the same one-minute readiness lag and reactive demand floor.
            int prior = i + horizon - Dataset.DAY;
            int expected = horizon > 0 && prior >= 0 ? demand(rows.get(prior), policy) : needed;
            int desired = Math.clamp(Math.max(expected, needed), policy.min(), policy.max());
            lowMinutes = desired < ready ? lowMinutes + 1 : 0;
            if (elapsed != Long.MAX_VALUE) elapsed++;
            if (elapsed < policy.cooldownMinutes()) continue;
            if (desired > ready) {
                ready += Math.min(desired - ready, Math.min(ready, policy.stepUp()));
            } else if (lowMinutes >= 10 && elapsed >= 5) {
                ready--;
            } else {
                continue;
            }
            elapsed = 0;
            changes++;
        }
        return new Result(strategy, readyMinutes / 60d, above, changes, peak);
    }

    private static int demand(Sample sample, Policy policy) {
        return (int) Math.ceil(Math.max(sample.cpu() / (policy.cpuRequest() * policy.target()),
                sample.rps() / policy.safeRps()));
    }
}
