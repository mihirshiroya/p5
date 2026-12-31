package io.cloudscale.analytics;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

final class Dataset {
    static final int DAY = 1440;
    static final String SCHEMA = "demand-minute-v1";

    private Dataset() {}

    // Never interpolate telemetry loss as zero demand.
    static List<Sample> recent(List<Sample> input) {
        if (input.isEmpty()) throw new IllegalArgumentException("At least one sample is required");
        int start = 0;
        for (int i = 1; i < input.size(); i++) {
            var previous = input.get(i - 1).at();
            var current = input.get(i).at();
            if (!current.isAfter(previous)) throw new IllegalArgumentException("Samples must be chronological");
            if (!previous.plusSeconds(60).equals(current)) start = i;
        }
        return List.copyOf(input.subList(start, input.size()));
    }

    static void horizon(int minutes) {
        if (minutes < 5 || minutes > DAY) throw new IllegalArgumentException("Horizon must be 5–1440 minutes");
    }

    static String version(List<Sample> data) {
        var digest = sha256();
        var buffer = ByteBuffer.allocate(40);
        for (var row : data) {
            buffer.clear().putLong(row.at().getEpochSecond()).putInt(row.at().getNano())
                    .putDouble(row.cpu()).putDouble(row.memory()).putDouble(row.rps()).putInt(row.replicas());
            digest.update(buffer.array());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
