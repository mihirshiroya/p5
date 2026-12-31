package io.cloudscale.analytics;

public record Backtest(String datasetVersion, String target, int horizonMinutes,
                       Metrics seasonalNaive, Metrics holtWinters) {
    /** Ratios, not percentages. WAPE is undefined when all actual values are zero. */
    public record Metrics(int windows, double mae, double rmse, Double wape, double pinball, double coverage) {}

    static final class Score {
        private int windows, covered;
        private double absolute, squared, total, pinball;

        void add(double actual, double p50, double p90) {
            double error = Math.abs(actual - p50);
            windows++;
            if (actual <= p90) covered++;
            absolute += error;
            squared += error * error;
            total += actual;
            pinball += Math.max(.9 * (actual - p90), .1 * (p90 - actual));
        }

        Metrics result() {
            int denominator = Math.max(1, windows);
            return new Metrics(windows, absolute / denominator, Math.sqrt(squared / denominator),
                    total == 0 ? null : absolute / total, pinball / denominator, (double) covered / denominator);
        }
    }
}
