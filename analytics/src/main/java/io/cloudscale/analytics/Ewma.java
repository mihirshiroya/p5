package io.cloudscale.analytics;

/** Online exponentially weighted baseline. Score each observation before adding it. */
public final class Ewma {
    private int count;
    private double level;
    private double variance;

    public double expected() {
        return level;
    }

    public double update(double value) {
        if (!Sample.valid(value)) throw new IllegalArgumentException("Invalid observation");
        double difference = value - level;
        double noise = Math.max(1e-6, Math.max(Math.sqrt(variance), .05 * level));
        double score = count < 20 ? 0 : difference / noise;
        double alpha = count++ == 0 ? 1 : .05;
        // Cap outlier influence to avoid learning a sudden spike as normal.
        double change = score == 0 ? difference : Math.clamp(difference, -3 * noise, 3 * noise);
        level += alpha * change;
        variance = (1 - alpha) * (variance + alpha * change * change);
        return score;
    }
}
