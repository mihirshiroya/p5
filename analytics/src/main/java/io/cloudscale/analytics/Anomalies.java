package io.cloudscale.analytics;

import com.amazon.randomcutforest.RandomCutForest;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Anomalies {
    private Anomalies() {}

    public record Finding(Instant at, String metric, String severity, double observed,
                          double expected, String summary) {}

    /** Last 24 hours only, with one notification per sustained episode per metric. */
    public static List<Finding> detect(List<Sample> input) {
        if (input.isEmpty()) return List.of();
        var rows = Dataset.recent(input);
        var findings = new ArrayList<Finding>();
        var forest = RandomCutForest.builder().dimensions(3).sampleSize(128).numberOfTrees(20)
                .outputAfter(20).randomSeed(42).build();
        var signals = List.of(new Signal("CPU"), new Signal("MEMORY"), new Signal("RPS"));
        for (int i = Math.max(0, rows.size() - Dataset.DAY); i < rows.size(); i++) {
            Sample row = rows.get(i);
            float[] point = {(float) Math.log1p(row.cpu()), (float) Math.log1p(row.memory()),
                    (float) Math.log1p(row.rps())};
            double score = forest.getAnomalyScore(point);
            forest.update(point);
            for (var signal : signals) signal.inspect(row, score, findings);
        }
        checkMemoryTrend(rows, findings);
        return List.copyOf(findings);
    }

    private static final class Signal {
        private final String metric;
        private final Ewma baseline = new Ewma();
        private int consecutive, quiet;
        private boolean open;

        Signal(String metric) {
            this.metric = metric;
        }

        void inspect(Sample row, double score, List<Finding> findings) {
            double observed = row.value(metric);
            double expected = baseline.expected();
            double deviation = Math.abs(baseline.update(observed));
            if (deviation < 4 || (score < 1.2 && deviation < 8)) {
                consecutive = 0;
                if (++quiet >= 10) open = false;
                return;
            }
            quiet = 0;
            consecutive++;
            if (open || (consecutive < 2 && deviation < 8)) return;
            String direction = observed > expected ? "spike" : "drop";
            String summary = String.format(Locale.ROOT, "%s %s, %.1f deviations from EWMA, forest score %.2f",
                    metric, direction, deviation, score);
            findings.add(new Finding(row.at(), metric, deviation >= 8 ? "CRITICAL" : "WARNING",
                    observed, expected, summary));
            open = true;
        }
    }

    private static void checkMemoryTrend(List<Sample> rows, List<Finding> findings) {
        if (rows.size() < 61) return;
        var last = rows.getLast();
        var start = rows.get(rows.size() - 61);
        if (start.replicas() < 1 || last.memory() <= start.memory() * 1.1) return;
        int growing = 0;
        for (int i = rows.size() - 60; i < rows.size(); i++) {
            if (rows.get(i).replicas() != start.replicas()) return;
            if (rows.get(i).memory() > rows.get(i - 1).memory()) growing++;
        }
        if (growing >= 54) findings.add(new Finding(last.at(), "MEMORY", "WARNING", last.memory(), start.memory(),
                "Sustained memory growth for one hour at fixed replica count, investigate a possible leak"));
    }

    public static double burnRate(double targetAvailability, long failedRequests, long requests) {
        if (!(targetAvailability > 0 && targetAvailability < 1) || requests <= 0 ||
                failedRequests < 0 || failedRequests > requests) throw new IllegalArgumentException("Invalid SLO inputs");
        return ((double) failedRequests / requests) / (1 - targetAvailability);
    }
}
