package io.cloudscale.analytics;

import java.util.List;

import static io.cloudscale.analytics.Dataset.DAY;

/** Distribution shift over complete days. This suggests a review, never changes a model. */
public final class Drift {
    private Drift() {}

    public record Report(String fingerprint, int referenceMinutes, int recentMinutes, double meanShift,
                         double standardizedShift, boolean retrainSuggested) {}

    public static Report inspect(List<Sample> samples, String target) {
        var rows = Dataset.recent(samples);
        int days = Math.min(7, rows.size() / DAY);
        int minutes = days == 0 ? rows.size() : days * DAY;
        double[] values = rows.subList(rows.size() - minutes, rows.size()).stream()
                .mapToDouble(row -> row.value(target)).toArray();
        String fingerprint = classify(values);
        if (days < 2) return new Report(fingerprint, 0, minutes, 0, 0, false);
        int split = minutes - DAY;
        double baseline = average(values, 0, split);
        double change = average(values, split, minutes) - baseline;
        double variance = 0;
        for (int i = 0; i < split; i++) variance += Math.pow(values[i] - baseline, 2);
        double scale = Math.max(Math.sqrt(variance / split), Math.max(1e-6, .05 * baseline));
        double shift = change / scale;
        return new Report(fingerprint, split, DAY, change, shift, Math.abs(shift) >= 2);
    }

    private static double average(double[] data, int start, int end) {
        double sum = 0;
        for (int i = start; i < end; i++) sum += data[i];
        return sum / (end - start);
    }

    private static String classify(double[] values) {
        if (values.length < 60) return "UNKNOWN";
        double mean = average(values, 0, values.length);
        int idle = 0;
        double variance = 0, covariance = 0, before = 0, after = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] < .05 * mean) idle++;
            double diff = values[i] - mean;
            variance += diff * diff;
            if (i >= DAY) {
                double yesterday = values[i - DAY] - mean;
                before += yesterday * yesterday;
                after += diff * diff;
                covariance += diff * yesterday;
            }
        }
        if (idle >= values.length / 2) return "BATCH";
        if (Math.sqrt(variance / values.length) <= .1 * mean) return "STEADY";
        if (values.length >= 2 * DAY && covariance > .6 * Math.sqrt(before * after)) return "PERIODIC";
        return "BURSTY";
    }
}
