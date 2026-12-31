package io.cloudscale.analytics;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class Scaling {
    private Scaling() {}

    public record Context(Instant now, int replicas, int capacity, int hpaMax, boolean agentHealthy,
                          boolean frozen, boolean criticalIncident, Instant lastAction,
                          int lowMinutes, int shadowDays, boolean autoEnabled) {}

    public record Decision(int desired, String action, boolean approvable, boolean automatic,
                           List<String> reasons, Instant expiresAt) {}

    public static Decision decide(Policy policy, Forecast cpu, Forecast rps, Context context) {
        int current = context.replicas;
        if (context.frozen) return hold(context, "Emergency freeze is active");
        if (!context.agentHealthy) return hold(context, "Agent unavailable, leave control to HPA");
        int ceiling = Math.min(policy.max(), Math.min(context.capacity, context.hpaMax));
        if (current < policy.min() || current > ceiling) {
            return hold(context, "Current scale outside policy, HPA or capacity bounds, review manually");
        }
        if (!valid(cpu, "CPU", context.now) || !valid(rps, "RPS", context.now)
                || cpu.horizonMinutes() != rps.horizonMinutes() || !cpu.asOf().equals(rps.asOf())
                || !cpu.datasetVersion().equals(rps.datasetVersion())) {
            return hold(context, "Missing, stale or inconsistent forecasts, leave control to HPA");
        }
        boolean cold = cpu.coldStart() || rps.coldStart();
        if (!cold && (!reliable(cpu) || !reliable(rps))) {
            return hold(context, "Forecast coverage outside 85–95%, leave control to HPA");
        }
        int byCpu = (int) Math.ceil(cpu.p90() / (policy.cpuRequest() * policy.target()));
        int byRps = (int) Math.ceil(rps.p90() / policy.safeRps());
        int wanted = Math.max(byCpu, byRps);
        int desired = Math.clamp(wanted, policy.min(), ceiling);
        boolean down = desired < current;
        int cooldown = Math.max(down ? 5 : 0, policy.cooldownMinutes());
        if (context.lastAction != null && context.lastAction.isAfter(context.now.minusSeconds(cooldown * 60L))) {
            return hold(context, "Cooldown in effect");
        }
        if (down && context.criticalIncident) return hold(context, "Critical incident blocks scale-down");
        if (down && context.lowMinutes < 10) return hold(context, "Require ten minutes of stable low demand");
        int maxUp = Math.min(current, policy.stepUp());
        // Limit downward movement to one pod. HPA can continue to react above the proposed floor.
        int bounded = (int) Math.min((long) current + maxUp, Math.max(current - 1, desired));
        var reasons = new ArrayList<String>();
        reasons.add("p90 CPU needs " + byCpu + " pods and traffic needs " + byRps);
        if (desired != wanted) reasons.add("Bounded to [" + policy.min() + ", " + ceiling + "] by policy, HPA and capacity");
        if (bounded != desired) reasons.add("Step limit applies");
        if (cold) reasons.add("Less than seven days of history, recommendation only");
        if (policy.mode().equals("OBSERVE")) reasons.add("Observe mode, no action");
        boolean actionable = bounded != current && !cold && !policy.mode().equals("OBSERVE");
        boolean automatic = actionable && policy.mode().equals("AUTOMATIC") && context.autoEnabled && context.shadowDays >= 14;
        if (actionable && policy.mode().equals("AUTOMATIC") && !automatic) {
            reasons.add("Automatic action requires opt-in and 14 days of shadow evaluation");
        }
        String action = bounded > current ? "UP" : bounded < current ? "DOWN" : "HOLD";
        return new Decision(bounded, action, actionable, automatic, List.copyOf(reasons), cpu.asOf().plusSeconds(120));
    }

    private static boolean valid(Forecast prediction, String target, Instant now) {
        return prediction != null && target.equals(prediction.target()) && prediction.asOf() != null
                && !prediction.asOf().isAfter(now) && prediction.asOf().isAfter(now.minusSeconds(120))
                && Sample.valid(prediction.p50()) && Sample.valid(prediction.p90()) && prediction.p90() >= prediction.p50()
                && prediction.datasetVersion() != null && prediction.horizonMinutes() >= 5
                && prediction.horizonMinutes() <= Dataset.DAY;
    }

    private static boolean reliable(Forecast prediction) {
        return prediction.windows() >= 4 && prediction.coverage() >= .85 && prediction.coverage() <= .95;
    }

    private static Decision hold(Context context, String reason) {
        return new Decision(context.replicas, "HOLD", false, false, List.of(reason), context.now);
    }
}
