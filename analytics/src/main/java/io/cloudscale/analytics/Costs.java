package io.cloudscale.analytics;

import java.util.Arrays;
import java.util.List;

public final class Costs {
    private Costs() {}

    /** Hours are replica-hours. Prices and amounts use the same currency. */
    public record Estimate(double hours, double cpuCost, double memoryCost, double total,
                           double estimatedSavings, double suggestedCpu, double suggestedMemoryMiB,
                           String confidence, String assumptions) {}

    public static Estimate estimate(List<Sample> rows, double cpuPerPod, double memoryMiBPerPod,
                                    double cpuHourPrice, double gibHourPrice) {
        for (double value : new double[]{cpuPerPod, memoryMiBPerPod, cpuHourPrice, gibHourPrice}) {
            if (!Sample.valid(value)) throw new IllegalArgumentException("Invalid price book or request");
        }
        double[] cpu = new double[rows.size()];
        double[] memory = new double[rows.size()];
        int n = 0;
        long replicaMinutes = 0;
        boolean gaps = false;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            if (i > 0) {
                var prior = rows.get(i - 1).at();
                if (!row.at().isAfter(prior)) throw new IllegalArgumentException("Duplicate or unordered costs");
                gaps |= !row.at().equals(prior.plusSeconds(60));
            }
            if (row.replicas() == 0) continue;
            replicaMinutes += row.replicas();
            cpu[n] = row.cpu() / row.replicas();
            memory[n++] = row.memory() / row.replicas();
        }
        double hours = replicaMinutes / 60d;
        double cpuCost = hours * cpuPerPod * cpuHourPrice;
        double memoryCost = hours * (memoryMiBPerPod / 1024) * gibHourPrice;
        double total = cpuCost + memoryCost;
        boolean sufficient = n >= 60;
        double suggestedCpu = sufficient ? Math.max(.01, request(cpu, n)) : cpuPerPod;
        double suggestedMemory = sufficient ? Math.max(16, Math.ceil(request(memory, n))) : memoryMiBPerPod;
        double revised = hours * (suggestedCpu * cpuHourPrice + suggestedMemory / 1024 * gibHourPrice);
        String confidence = !gaps && n >= 7 * Dataset.DAY ? "HIGH" : !gaps && n >= Dataset.DAY ? "MEDIUM" : "LOW";
        String assumptions = "Observed replica-minutes at fixed request prices. Missing minutes excluded. "
                + (sufficient ? "Per-pod p95 usage plus 20% headroom, unchanged replica count."
                              : "Under 60 occupied minutes, no savings projected.");
        return new Estimate(hours, cpuCost, memoryCost, total, Math.max(0, total - revised),
                suggestedCpu, suggestedMemory, confidence, assumptions);
    }

    private static double request(double[] usage, int n) {
        Arrays.sort(usage, 0, n);
        return usage[(int) Math.ceil(n * .95) - 1] * 1.2;
    }
}
