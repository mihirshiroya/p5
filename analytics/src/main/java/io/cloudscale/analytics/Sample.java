package io.cloudscale.analytics;

import java.time.Instant;

/** Workload totals, never per-pod utilisation. Memory in MiB and CPU in cores. */
public record Sample(Instant at, double cpu, double memory, double rps, int replicas) {
    public Sample {
        if (at == null || replicas < 0 || !valid(cpu) || !valid(memory) || !valid(rps)) {
            throw new IllegalArgumentException("Invalid workload sample");
        }
    }

    static boolean valid(double value) {
        return value >= 0 && Double.isFinite(value);
    }

    public double value(String target) {
        return switch (target) {
            case "CPU" -> cpu;
            case "MEMORY" -> memory;
            case "RPS" -> rps;
            default -> throw new IllegalArgumentException("Expected CPU, MEMORY or RPS");
        };
    }
}
