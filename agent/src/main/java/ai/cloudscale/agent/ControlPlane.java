package ai.cloudscale.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.Map;

final class ControlPlane {
    record Credentials(String token, String clusterId) {
        Credentials {
            if (token == null || token.isBlank() || clusterId == null || clusterId.isBlank()) {
                throw new IllegalArgumentException("Invalid enrollment response");
            }
        }
    }

    static final ObjectMapper JSON = new ObjectMapper();
    private final URI api;
    private final HttpClient client;
    private final Path cache;
    private Credentials credentials;

    ControlPlane(URI endpoint, HttpClient client, Path state) {
        if (!"https".equals(endpoint.getScheme()) || endpoint.getHost() == null || endpoint.getUserInfo() != null) {
            throw new IllegalArgumentException("Expected HTTPS control plane");
        }
        this.api = endpoint.resolve("/api/v1/agent/");
        this.client = client;
        this.cache = state.resolve("credentials.json");
    }

    Credentials connect(Path secret) throws Exception {
        if (credentials != null) return credentials;
        if (Files.exists(cache)) {
            credentials = JSON.readValue(cache.toFile(), Credentials.class);
        } else {
            var response = post("enroll", Map.of(), Files.readString(secret.resolve("token")).trim());
            var enrolled = JSON.treeToValue(response, Credentials.class);
            var tmp = Files.createTempFile(cache.getParent(), ".enroll-", ".tmp",
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            JSON.writeValue(tmp.toFile(), enrolled);
            Files.move(tmp, cache, StandardCopyOption.ATOMIC_MOVE);
            credentials = enrolled;
        }
        return credentials;
    }

    JsonNode send(String path, Object body) throws IOException, InterruptedException {
        return post(path, body, credentials.token());
    }

    private JsonNode post(String path, Object body, String token) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(api.resolve(path))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new IOException(path + " HTTP " + response.statusCode());
        }
        return JSON.readTree(response.body());
    }
}
