package ru.voboost.tests.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.agents.ClusterObservation.PedestrianWarningTarget;

class DaemonClusterLogDeliveryTest {
    private static final String ANDROID = "11111111-1111-1111-1111-111111111111";
    private static final String OLD_ANDROID = "22222222-2222-2222-2222-222222222222";
    private static final String EPOCH = "a".repeat(64);
    private static final String OLD_EPOCH = "b".repeat(64);
    private static final PedestrianWarningTarget TARGET = new PedestrianWarningTarget("qnx-boot", EPOCH, "42");

    @TempDir Path directory;

    @Test void earliestDeliveredHideUsesCurrentBootDaemonAndLightPid() throws Exception {
        Path rows = records(row(ANDROID, OLD_EPOCH, "42", 120), row(OLD_ANDROID, EPOCH, "42", 90),
                row(ANDROID, EPOCH, "99", 200), row(ANDROID, EPOCH, "42", 3200),
                row(ANDROID, EPOCH, "42", 2950));
        JsonObject proof = InstallerLogs.pedestrianWarningClusterLog(context(), rows, ANDROID, TARGET);
        assertEquals("2950", proof.get("firstDeliveredHideQnxBootMs").getAsString());
        assertEquals("qnx-boot", proof.get("qnxBootId").getAsString());
    }

    @Test void staleHealthAndHistoryCannotConfirmDelivery() throws Exception {
        Path rows = records(row(ANDROID, OLD_EPOCH, "42", 120), row(OLD_ANDROID, EPOCH, "42", 90));
        assertThrows(IOException.class, () -> InstallerLogs.pedestrianWarningClusterLog(context(), rows, ANDROID, TARGET));
        var stale = context();
        stale.getAsJsonObject("diagnosticBundle").getAsJsonObject("cluster").getAsJsonObject("delivery")
                .addProperty("sourceSession", OLD_EPOCH);
        Path current = records(row(ANDROID, EPOCH, "42", 3000));
        assertThrows(IOException.class, () -> InstallerLogs.pedestrianWarningClusterLog(stale, current, ANDROID, TARGET));
    }

    @Test void invalidTimeOrBatchBeyondCursorFails() throws Exception {
        var invalid = row(ANDROID, EPOCH, "42", 3000);
        invalid.getAsJsonObject("fields").addProperty("qnx.observedBootMs", "18446744073709551616");
        Path timestamp = records(invalid);
        assertThrows(IOException.class, () -> InstallerLogs.pedestrianWarningClusterLog(context(), timestamp, ANDROID, TARGET));
        invalid = row(ANDROID, EPOCH, "42", 3000);
        invalid.getAsJsonObject("fields").addProperty("qnxBatchSequence", "10");
        Path cursor = records(invalid);
        assertThrows(IOException.class, () -> InstallerLogs.pedestrianWarningClusterLog(context(), cursor, ANDROID, TARGET));
    }

    private static JsonObject context() throws IOException {
        return RunFiles.parse("""
                {"schemaVersion":1,"logSource":"root-owned-segments","diagnosticBundle":{
                  "bootIds":["%s"],"cluster":{"status":"delivered","delivery":{
                    "schemaVersion":1,"bootId":"%s","status":"connected","sourceSession":"%s","sequence":9
                  }}
                }}
                """.formatted(ANDROID, ANDROID, EPOCH));
    }

    private static JsonObject row(String android, String session, String pid, long milliseconds) throws IOException {
        return RunFiles.parse("""
                {"schemaVersion":2,"bootId":"%s","writerId":"%s",
                 "source":{"kind":"qnx","id":"%s"},"component":"agent","message":"PW indicator hidden by saved setting",
                 "fields":{"qnx.agent":"vehicle-drive-pedestrian-warning","qnxSource":"preload:%s",
                   "qnxBatchSequence":"7","qnx.observedBootMs":"%d"}}
                """.formatted(android, "c".repeat(32), session, pid, milliseconds));
    }

    private Path records(JsonObject... rows) throws IOException {
        Path path = Files.createTempFile(directory, "cluster-log-", ".jsonl");
        var content = new StringBuilder();
        for (JsonObject row : rows) content.append(row).append('\n');
        Files.writeString(path, content);
        return path;
    }
}
