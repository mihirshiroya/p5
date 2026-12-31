package io.cloudscale.analytics;

import java.util.Set;

public record Policy(int min, int max, double target, double cpuRequest, double safeRps,
                     int cooldownMinutes, int stepUp, String mode) {
    public Policy {
        if (min < 1 || max < min || !(target > 0 && target <= 1) ||
                !(cpuRequest > 0) || !Double.isFinite(cpuRequest) || !(safeRps > 0) || !Double.isFinite(safeRps) ||
                cooldownMinutes < 0 || stepUp < 1 || stepUp > 4 ||
                mode == null || !Set.of("OBSERVE", "RECOMMEND", "AUTOMATIC").contains(mode)) {
            throw new IllegalArgumentException("Invalid scaling policy");
        }
    }
}
