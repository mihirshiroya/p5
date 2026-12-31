package io.cloudscale.analytics;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import ml.dmlc.xgboost4j.java.Booster;
import ml.dmlc.xgboost4j.java.DMatrix;
import ml.dmlc.xgboost4j.java.XGBoost;
import ml.dmlc.xgboost4j.java.XGBoostError;

import static io.cloudscale.analytics.Dataset.DAY;

/** CPU-bound worker operation. The API must not train models on the request path. */
public final class Trainer {
    private Trainer() {}

    public record Candidate(String target, int horizonMinutes, String datasetVersion, String featureSchema,
                            byte[] artifact, String checksum, Backtest.Metrics metrics,
                            Backtest.Metrics seasonalNaive, int folds) {
        public Candidate {
            artifact = artifact.clone();
        }

        @Override public byte[] artifact() {
            return artifact.clone();
        }

        public boolean verified() {
            return Dataset.SCHEMA.equals(featureSchema) && checksum.equals(hash(artifact));
        }
    }

    private static String hash(byte[] bytes) {
        return HexFormat.of().formatHex(Dataset.sha256().digest(bytes));
    }

    public static Candidate train(List<Sample> input, String target, int minutes) {
        Dataset.horizon(minutes);
        var data = Dataset.recent(input);
        if (data.size() < 7 * DAY) throw new IllegalArgumentException("Seven complete days required");
        int folds = 4;
        var scores = new Backtest.Score();
        var naive = new Backtest.Score();
        try {
            // Four held-out days. Fit up to the earliest origin, never up to the first target.
            for (int day = folds; day >= 1; day--) {
                int first = data.size() - day * DAY;
                Booster model = fit(data, target, minutes, first - minutes);
                try {
                    var x = matrix(data, target, minutes, first - minutes, DAY);
                    try {
                        var quantiles = model.predict(x);
                        for (int i = 0; i < DAY; i++) {
                            double actual = data.get(first + i).value(target);
                            double seasonal = data.get(first + i - DAY).value(target);
                            double median = Math.max(0, quantiles[i][0]);
                            scores.add(actual, median, Math.max(median, quantiles[i][1]));
                            naive.add(actual, seasonal, seasonal);
                        }
                    } finally {
                        x.dispose();
                    }
                } finally {
                    model.dispose();
                }
            }
            var model = fit(data, target, minutes, data.size() - 1);
            try {
                byte[] bytes = model.toByteArray("ubj");
                return new Candidate(target, minutes, Dataset.version(data), Dataset.SCHEMA,
                        bytes, hash(bytes), scores.result(), naive.result(), folds);
            } finally {
                model.dispose();
            }
        } catch (XGBoostError e) {
            throw new IllegalStateException("Training failed", e);
        }
    }

    private static Booster fit(List<Sample> data, String target, int minutes, int cutoff) throws XGBoostError {
        int start = 59;
        int rows = cutoff - minutes - start + 1;
        var x = matrix(data, target, minutes, start, rows);
        try {
            float[] y = new float[rows];
            for (int i = 0; i < rows; i++) y[i] = (float) data.get(start + i + minutes).value(target);
            x.setLabel(y);
            var params = Map.<String, Object>of("objective", "reg:quantileerror", "quantile_alpha", "[0.5, 0.9]",
                    "tree_method", "hist", "max_depth", 4, "eta", .12, "seed", 1, "nthread", 1);
            return XGBoost.train(x, params, 40, Map.of(), null, null);
        } finally {
            x.dispose();
        }
    }

    private static DMatrix matrix(List<Sample> data, String target, int minutes, int from, int n) throws XGBoostError {
        float[] first = Features.at(data, from, target, minutes);
        int width = first.length;
        float[] batch = Arrays.copyOf(first, width * n);
        for (int i = 1; i < n; i++) {
            System.arraycopy(Features.at(data, from + i, target, minutes), 0, batch, i * width, width);
        }
        return new DMatrix(batch, n, width, Float.NaN);
    }

    static Forecast infer(Candidate model, List<Sample> data) {
        if (!model.verified()) throw new IllegalArgumentException("Invalid model schema or checksum");
        try {
            Booster booster = XGBoost.loadModel(model.artifact);
            try {
                booster.setParam("nthread", 1);
                var x = matrix(data, model.target, model.horizonMinutes, data.size() - 1, 1);
                try {
                    float[] bounds = booster.predict(x)[0];
                    double median = Math.max(0, bounds[0]);
                    double upper = Math.max(median, bounds[1]);
                    if (!Sample.valid(upper)) throw new IllegalStateException("Invalid output");
                    return new Forecast(model.target, model.horizonMinutes, Forecast.unitFor(model.target),
                            median, upper, "xgb-" + model.checksum.substring(0, 12), model.featureSchema,
                            Dataset.version(data), data.getLast().at(), false, model.metrics.coverage(), model.metrics.windows());
                } finally {
                    x.dispose();
                }
            } finally {
                booster.dispose();
            }
        } catch (XGBoostError | java.io.IOException e) {
            throw new IllegalStateException("Inference failed", e);
        }
    }
}
