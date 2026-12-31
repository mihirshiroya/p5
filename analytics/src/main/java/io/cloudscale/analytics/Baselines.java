package io.cloudscale.analytics;

import java.util.Arrays;
import java.util.List;

import static io.cloudscale.analytics.Dataset.DAY;

/** Rolling-origin evaluation. An origin i can only use labels that arrived on or before i. */
public final class Baselines {
    private Baselines() {}

    public static Forecast forecast(List<Sample> input, String target, int horizonMinutes) {
        var data = Dataset.recent(input);
        var evaluation = evaluate(data, target, horizonMinutes);
        var naive = evaluation.naive;
        var hw = evaluation.hw;
        boolean smooth = hw.score.windows() >= 4 && hw.score.mae() < naive.score.mae();
        var chosen = smooth ? hw : naive;
        String name = smooth ? "holt-winters" : "seasonal-naive";
        if (data.size() < DAY) name = smooth ? "holt" : "last-value";
        return new Forecast(target, horizonMinutes, Forecast.unitFor(target), chosen.p50, chosen.p90,
                name + "-v1", Dataset.SCHEMA, Dataset.version(data), data.getLast().at(),
                data.size() < 7 * DAY, chosen.score.coverage(), chosen.score.windows());
    }

    public static Backtest backtest(List<Sample> input, String target, int horizonMinutes) {
        var data = Dataset.recent(input);
        var evaluation = evaluate(data, target, horizonMinutes);
        return new Backtest(Dataset.version(data), target, horizonMinutes, evaluation.naive.score, evaluation.hw.score);
    }

    private record Prediction(double p50, double p90, Backtest.Metrics score) {}
    private record Evaluation(Prediction naive, Prediction hw) {}

    private static Evaluation evaluate(List<Sample> data, String target, int h) {
        Dataset.horizon(h);
        double[] values = data.stream().mapToDouble(row -> row.value(target)).toArray();
        double[] naive = new double[values.length];
        double[] hw = new double[values.length];
        // Damped additive Holt-Winters, with one day of warmup before seasonality.
        double[] season = new double[DAY];
        double level = values[0], trend = 0;
        double damping = .96;
        double steps = damping * (1 - Math.pow(damping, h)) / (1 - damping);
        for (int i = 0; i < values.length; i++) {
            double old = level;
            double offset = season[i % DAY];
            level = .2 * (values[i] - offset) + .8 * (old + damping * trend);
            trend = .04 * (level - old) + .96 * damping * trend;
            season[i % DAY] = .25 * (values[i] - level) + .75 * offset;
            hw[i] = Math.max(0, level + steps * trend + (i + 1 >= DAY ? season[(i + h) % DAY] : 0));
            naive[i] = i + h >= DAY ? values[i + h - DAY] : values[i];
        }
        return new Evaluation(score(values, naive, h), score(values, hw, h));
    }

    private static Prediction score(double[] values, double[] predicted, int h) {
        var score = new Backtest.Score();
        int last = values.length - 1;
        // Evaluate every completed origin in the last day. A fixed stride can alias periodic bursts.
        int first = Math.max(0, last - h - DAY + 1);
        double[] residuals = new double[DAY];
        int size = 0;
        double upper = 0;
        for (int i = Math.max(0, first - DAY + 1); i <= last; i++) {
            // Insert a forecast error only when its label is observed. Keep the latest day sorted.
            if (i >= h) {
                if (size == DAY) {
                    double expired = values[i - DAY] - predicted[i - DAY - h];
                    int old = Arrays.binarySearch(residuals, expired);
                    System.arraycopy(residuals, old + 1, residuals, old, --size - old);
                }
                double error = values[i] - predicted[i - h];
                int pos = Arrays.binarySearch(residuals, 0, size, error);
                if (pos < 0) pos = -pos - 1;
                System.arraycopy(residuals, pos, residuals, pos + 1, size - pos);
                residuals[pos] = error;
                size++;
            }
            upper = predicted[i] + (size == 0 ? 0 : Math.max(0, residuals[(int) Math.ceil(.9 * size) - 1]));
            if (i >= first && i <= last - h) score.add(values[i + h], predicted[i], upper);
        }
        return new Prediction(predicted[last], upper, score.result());
    }
}
