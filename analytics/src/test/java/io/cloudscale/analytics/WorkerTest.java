package io.cloudscale.analytics;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class WorkerTest {
    @Test void csvArtifactAndTracking(@TempDir Path dir) throws Exception {
        Path input = dir.resolve("cpu.csv");
        String header = "at,cpu,memory,rps,replicas\n";
        String row = "1970-01-01T00:00:00Z,1.2,200,50,3\n";
        Files.writeString(input, header + row);
        assertEquals(new Sample(Instant.EPOCH, 1.2, 200, 50, 3), Worker.read(input).getFirst());
        Files.writeString(input, header + row + "1970-01-01T00:02:00Z,1.2,200,50,3\n");
        assertThrows(IllegalArgumentException.class, () -> Worker.read(input));

        byte[] bytes = {1, 2, 3};
        var scores = new Backtest.Metrics(10, .1, .12, .08, .02, .9);
        var model = new Trainer.Candidate("CPU", 5, "dataset", Dataset.SCHEMA, bytes,
                HexFormat.of().formatHex(Dataset.sha256().digest(bytes)), scores, scores, 4);
        Path output = dir.resolve("out");
        Worker.save(output, model);
        assertArrayEquals(bytes, Files.readAllBytes(output.resolve("model.ubj")));
        assertTrue(Files.readString(output.resolve("manifest.json")).contains(model.checksum()));
        assertThrows(FileAlreadyExistsException.class, () -> Worker.save(output, model));

        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new ConcurrentHashMap<String, String>();
        server.createContext("/api/2.0/mlflow/runs/", exchange -> {
            try (exchange) {
                String operation = exchange.getRequestURI().getPath().substring("/api/2.0/mlflow/runs/".length());
                requests.put(operation, new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                String json = operation.equals("create") ? "{\"run\":{\"info\":{\"run_id\":\"example\"}}}" : "{}";
                byte[] body = json.getBytes(UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            assertThrows(IllegalArgumentException.class, () -> Worker.track(url, "0", "token", model));
            Worker.track(url, "0", null, model);
            assertTrue(requests.get("create").contains("cloudscale-CPU"));
            assertTrue(requests.get("log-batch").contains("xgb.wape"));
            assertTrue(requests.get("log-batch").contains("seasonal.wape"));
            assertTrue(requests.get("update").contains("FINISHED"));
        } finally {
            server.stop(0);
        }
    }
}
