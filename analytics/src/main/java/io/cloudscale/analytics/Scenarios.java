package io.cloudscale.analytics;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class Scenarios {
    private Scenarios() {}

    public static List<Sample> generate(Instant start, int minutes, String scenario, long seed) {
        if (minutes < 1 || minutes > 90 * Dataset.DAY) throw new IllegalArgumentException("Expected 1 minute to 90 days");
        var random = new Random(seed);
        var data = new ArrayList<Sample>(minutes);
        for (int i = 0; i < minutes; i++) {
            double progress = (double) i / minutes;
            double level = .7 + .35 * Math.sin(i * 2 * Math.PI / Dataset.DAY) + .03 * random.nextGaussian();
            double factor = switch (scenario) {
                case "normal", "leak", "cpu-bound", "shortage" -> 1;
                case "burst" -> progress >= .75 && progress < .85 ? 4 : 1;
                case "ramp" -> 1 + 3 * progress;
                case "drop" -> progress >= .5 ? .25 : 1;
                default -> throw new IllegalArgumentException("Unknown scenario");
            };
            double demand = Math.max(.05, level * factor);
            double cpu = demand * (scenario.equals("cpu-bound") ? 3 : 1);
            double memory = 380 + demand * 120 + (scenario.equals("leak") ? i * .1 : 0);
            data.add(new Sample(start.plusSeconds(60L * i), cpu, memory, demand * 500,
                    scenario.equals("shortage") ? 1 : 3));
        }
        return List.copyOf(data);
    }
}
