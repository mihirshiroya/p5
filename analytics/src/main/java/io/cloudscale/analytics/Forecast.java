package io.cloudscale.analytics;

import java.time.Instant;

public record Forecast(String target, int horizonMinutes, String unit, double p50, double p90,
                       String modelVersion, String featureSchema, String datasetVersion, Instant asOf,
                       boolean coldStart, double coverage, int windows) {
    static String unitFor(String target) {
        return switch (target) {
            case "CPU" -> "cores";
            case "MEMORY" -> "MiB";
            case "RPS" -> "requests/s";
            default -> throw new IllegalArgumentException("Unknown target");
        };
    }
}
