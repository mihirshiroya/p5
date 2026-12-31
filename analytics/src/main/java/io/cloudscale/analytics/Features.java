package io.cloudscale.analytics;

import java.time.ZoneOffset;
import java.util.List;

/** Single training and inference transform. No access to later observations. */
public final class Features {
    private Features() {}

    public static float[] at(List<Sample> rows, int origin, String target, int horizon) {
        Dataset.horizon(horizon);
        if (origin < 59) throw new IllegalArgumentException("Need 60 minutes of history");
        Sample current = rows.get(origin);
        var future = current.at().plusSeconds(60L * horizon).atZone(ZoneOffset.UTC);
        double hour = 2 * Math.PI * (future.getHour() + future.getMinute() / 60d) / 24;
        double day = 2 * Math.PI * future.getDayOfWeek().getValue() / 7;
        double sum = 0, square = 0, peak = 0;
        for (int i = origin - 59; i <= origin; i++) {
            double value = rows.get(i).value(target);
            sum += value;
            square += value * value;
            peak = Math.max(peak, value);
        }
        double mean = sum / 60;
        double last = current.value(target);
        double lag5 = rows.get(origin - 5).value(target);
        int seasonal = origin + horizon - Dataset.DAY;
        return new float[] {
                (float) last, (float) lag5, (float) rows.get(origin - 15).value(target),
                seasonal < 0 ? Float.NaN : (float) rows.get(seasonal).value(target),
                (float) mean, (float) Math.sqrt(Math.max(0, square / 60 - mean * mean)),
                (float) peak, (float) ((last - lag5) / 5), (float) current.rps(),
                (float) Math.sin(hour), (float) Math.cos(hour), (float) Math.sin(day), (float) Math.cos(day)
        };
    }
}
