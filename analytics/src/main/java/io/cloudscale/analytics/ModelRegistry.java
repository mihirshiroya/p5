package io.cloudscale.analytics;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One in-memory registry per tenant, workload, target and horizon. Only trusted worker
 * artifacts belong here. Persist versions and approvals outside this object when needed.
 */
public final class ModelRegistry {
    public record Version(String checksum, String datasetVersion, String featureSchema, boolean champion,
                          Backtest.Metrics metrics, Backtest.Metrics seasonalNaive, int folds) {}
    public record Promotion(String checksum, String approver, Instant at, double latencyP95Millis,
                            double worstCriticalRegression) {}

    private final String target;
    private final int horizon;
    private final Map<String, Trainer.Candidate> models = new LinkedHashMap<>();
    private final ArrayDeque<String> active = new ArrayDeque<>();
    private final List<Promotion> approvals = new ArrayList<>();

    public ModelRegistry(String target, int horizonMinutes) {
        Forecast.unitFor(target);
        Dataset.horizon(horizonMinutes);
        this.target = target;
        this.horizon = horizonMinutes;
    }

    public synchronized void register(Trainer.Candidate model) {
        if (!model.verified() || !target.equals(model.target()) || horizon != model.horizonMinutes()) {
            throw new IllegalArgumentException("Artifact does not match registry");
        }
        models.putIfAbsent(model.checksum(), model);
    }

    public synchronized List<Version> versions() {
        return models.values().stream().map(m -> new Version(m.checksum(), m.datasetVersion(),
                m.featureSchema(), m.checksum().equals(active.peek()), m.metrics(), m.seasonalNaive(), m.folds())).toList();
    }

    public synchronized List<Promotion> approvals() {
        return List.copyOf(approvals);
    }

    public synchronized void promote(String checksum, String approver, double latencyP95Millis,
                                     double worstCriticalRegression) {
        var model = models.get(checksum);
        if (model == null || !model.verified() || model.folds() < 4 || approver == null || approver.isBlank()
                || !Sample.valid(latencyP95Millis) || latencyP95Millis >= 150
                || !Double.isFinite(worstCriticalRegression) || worstCriticalRegression > .05
                || model.metrics().wape() == null || model.seasonalNaive().wape() == null
                || !(model.seasonalNaive().wape() > 0)
                || !(model.metrics().wape() <= .9 * model.seasonalNaive().wape())
                || !(model.metrics().coverage() >= .85 && model.metrics().coverage() <= .95)) {
            throw new IllegalArgumentException("Promotion gate failed");
        }
        if (checksum.equals(active.peek())) return;
        approvals.add(new Promotion(checksum, approver, Instant.now(), latencyP95Millis, worstCriticalRegression));
        active.push(checksum);
    }

    public synchronized void rollback() {
        active.poll();
    }

    public Forecast forecast(List<Sample> samples) {
        var data = Dataset.recent(samples);
        Trainer.Candidate champion;
        synchronized (this) {
            champion = models.get(active.peek());
        }
        if (champion != null && data.size() >= 7 * Dataset.DAY) {
            try {
                return Trainer.infer(champion, data);
            } catch (IllegalStateException | LinkageError failure) {
                System.getLogger(ModelRegistry.class.getName()).log(System.Logger.Level.WARNING,
                        "Inference unavailable. Serving baseline.", failure);
            }
        }
        return Baselines.forecast(data, target, horizon);
    }
}
