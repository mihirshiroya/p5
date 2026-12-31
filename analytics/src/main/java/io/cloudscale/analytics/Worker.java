package io.cloudscale.analytics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Isolated training executable. Inputs and tracking configuration belong to the operator. */
public final class Worker {
    private static final ObjectMapper JSON = new ObjectMapper();

    private Worker() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        if (args.length != 4) throw new IllegalArgumentException("Expected CSV_PATH TARGET HORIZON OUTPUT_DIR");
        var rows = read(Path.of(args[0]));
        int horizon = Integer.parseInt(args[2]);
        var model = Trainer.train(rows, args[1], horizon);
        Path output = Path.of(args[3]);
        save(output, model);
        System.out.println("Candidate saved to " + output + ". No promotion was performed.");
        String tracking = System.getenv("MLFLOW_TRACKING_URI");
        if (tracking != null && !tracking.isBlank()) {
            String experiment = System.getenv().getOrDefault("MLFLOW_EXPERIMENT_ID", "0");
            track(URI.create(tracking), experiment, System.getenv("MLFLOW_TRACKING_TOKEN"), model);
        }
    }

    static List<Sample> read(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            if (!"at,cpu,memory,rps,replicas".equals(reader.readLine())) {
                throw new IllegalArgumentException("Expected at,cpu,memory,rps,replicas header");
            }
            var samples = new ArrayList<Sample>();
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(",", -1);
                if (fields.length != 5) throw new IllegalArgumentException("Expected five fields per sample");
                samples.add(new Sample(Instant.parse(fields[0]), Double.parseDouble(fields[1]),
                        Double.parseDouble(fields[2]), Double.parseDouble(fields[3]), Integer.parseInt(fields[4])));
            }
            if (Dataset.recent(samples).size() != samples.size()) {
                throw new IllegalArgumentException("Input must be continuous at one-minute intervals");
            }
            return samples;
        }
    }

    static void save(Path output, Trainer.Candidate model) throws IOException {
        if (!model.verified()) throw new IllegalArgumentException("Invalid model");
        Files.createDirectory(output);
        Files.write(output.resolve("model.ubj"), model.artifact());
        var manifest = Map.of("target", model.target(), "horizonMinutes", model.horizonMinutes(),
                "datasetVersion", model.datasetVersion(), "featureSchema", model.featureSchema(),
                "checksum", model.checksum(), "folds", model.folds(), "metrics", model.metrics(),
                "seasonalNaive", model.seasonalNaive(), "state", "CANDIDATE");
        JSON.writerWithDefaultPrettyPrinter().writeValue(output.resolve("manifest.json").toFile(), manifest);
    }

    static void track(URI tracking, String experiment, String token, Trainer.Candidate model)
            throws IOException, InterruptedException {
        if (tracking.getHost() == null || tracking.getUserInfo() != null || tracking.getQuery() != null
                || tracking.getFragment() != null || !("https".equals(tracking.getScheme())
                || ("http".equals(tracking.getScheme()) && List.of("localhost", "127.0.0.1").contains(tracking.getHost())
                && token == null))) throw new IllegalArgumentException("Use HTTPS for MLflow or local HTTP without a token");
        String base = tracking.toString().replaceFirst("/$", "") + "/api/2.0/mlflow/runs/";
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            long time = System.currentTimeMillis();
            var response = post(http, base + "create", token, Map.of("experiment_id", experiment,
                    "start_time", time, "run_name", "cloudscale-" + model.target()));
            String id = response.at("/run/info/run_id").asText();
            if (id.isBlank()) throw new IOException("MLflow response missing run ID");
            var params = List.of(
                    Map.of("key", "datasetVersion", "value", model.datasetVersion()),
                    Map.of("key", "featureSchema", "value", model.featureSchema()),
                    Map.of("key", "horizonMinutes", "value", String.valueOf(model.horizonMinutes())),
                    Map.of("key", "checksum", "value", model.checksum()));
            var metrics = new ArrayList<Map<String, Object>>();
            addMetrics(metrics, "xgb", model.metrics(), time);
            addMetrics(metrics, "seasonal", model.seasonalNaive(), time);
            try {
                post(http, base + "log-batch", token, Map.of("run_id", id, "params", params, "metrics", metrics));
            } catch (IOException failure) {
                try {
                    post(http, base + "update", token, Map.of("run_id", id, "status", "FAILED",
                            "end_time", System.currentTimeMillis()));
                } catch (IOException updateFailure) {
                    failure.addSuppressed(updateFailure);
                }
                throw failure;
            }
            post(http, base + "update", token, Map.of("run_id", id, "status", "FINISHED",
                    "end_time", System.currentTimeMillis()));
        }
    }

    private static void addMetrics(List<Map<String, Object>> metrics, String prefix, Backtest.Metrics score, long time) {
        JSON.valueToTree(score).properties().forEach(entry -> {
            if (entry.getValue().isNumber()) metrics.add(Map.of("key", prefix + "." + entry.getKey(),
                    "value", entry.getValue().asDouble(), "timestamp", time, "step", 0));
        });
    }

    private static JsonNode post(HttpClient http, String endpoint, String token, Object payload)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(payload)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) throw new IOException("MLflow returned " + response.statusCode());
        return JSON.readTree(response.body());
    }
}
