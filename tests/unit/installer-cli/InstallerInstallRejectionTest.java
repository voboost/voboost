package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.RunFiles;

class InstallerInstallRejectionTest {
    private static final String FAILURE = "Install failed: QNX bootstrap helper identity unreadable: /var/voboost-stock-" + "1".repeat(64);
    private static final String BOOT = "8c91320e-d01b-40bc-8303-fbe3d7a5405c";
    private static final String DEVICE = "emulator-5574";
    private static final String SESSION = "d67806aa7f6d29cc8a4afbcaa9f647bc";
    @TempDir Path temporary;

    @Test void recognizesOnlyTheCanonicallyLoggedStockReadbackFailureBeforeTransfer() throws Exception {
        String expected = preflight();
        assertTrue(InstallMonitor.reportsLegacyStockReadbackFailure(expected + row(5, "error", FAILURE)));
        assertFalse(InstallMonitor.reportsLegacyStockReadbackFailure(expected + row(5, "info", FAILURE)));
        assertFalse(InstallMonitor.reportsLegacyStockReadbackFailure(expected + row(5, "error", FAILURE + ": extra")));
        assertFalse(InstallMonitor.reportsLegacyStockReadbackFailure(expected + row(5, "error", FAILURE.replace("-stock-", "-verify-"))));
        assertFalse(InstallMonitor.reportsLegacyStockReadbackFailure(expected
                + row(5, "info", "Sending the verified installation files to the head unit")
                + row(6, "error", FAILURE)));
        assertFalse(InstallMonitor.reportsLegacyStockReadbackFailure(expected + row(5, "error", FAILURE)
                + row(6, "info", "Connected to the head unit")));
    }

    @Test void rejectionKeepsFailedOutcomeAndRevalidatesOriginalAndFreshEvidence() throws Exception {
        Path check = RunFiles.directory(temporary.toRealPath().resolve("check-123"));
        Path lane = RunFiles.directory(check.resolve("installer"));
        Path work = RunFiles.directory(lane.resolve("session-456"));
        Path old = RunFiles.directory(work.resolve("observations-00000000-0000-4000-8000-000000000001"));
        Path current = RunFiles.directory(work.resolve("observations-00000000-0000-4000-8000-000000000002"));
        String machine = temporary.resolve("a9-voboost").toString();
        String manifest = "1".repeat(64);
        JsonObject report = RunFiles.parse("{\"status\":\"failed\",\"manifest\":\"" + manifest
                + "\",\"lanes\":{\"installer\":{\"status\":\"failed\",\"stage\":\"test\",\"cluster\":true,\"session\":\"" + SESSION + "\"}}}");
        report.getAsJsonObject("lanes").getAsJsonObject("installer").addProperty("machine", machine);
        RunFiles.write(check.resolve("report.json"), report);
        JsonObject input = RunFiles.parse("{\"phase\":\"first\",\"manifest\":\"" + manifest + "\",\"priorBoot\":\"" + BOOT
                + "\",\"device\":\"" + DEVICE + "\",\"process\":{\"command\":[\"binary\",\"--install\",\"--device\",\"" + DEVICE + "\"]}}");
        JsonObject process = input.getAsJsonObject("process");
        Path binary = check.resolve("candidate/volume/Voboost Installer.app/Contents/MacOS/voboost-installer");
        process.getAsJsonArray("command").set(0, new com.google.gson.JsonPrimitive(binary.toString()));
        Path stderr = Files.writeString(old.resolve("cli-5.err"), preflight() + row(5, "error", FAILURE));
        process.addProperty("stdout", work.relativize(Files.createFile(old.resolve("cli-5.out"))).toString());
        process.addProperty("stderr", work.relativize(stderr).toString());
        JsonObject exit = RunFiles.parse("{\"schemaVersion\":1,\"exit\":1,\"acceptanceVerified\":false,\"baseLifecycle\":\"failed\"}");
        exit.add("command", process.get("command").deepCopy());
        exit.addProperty("diagnostic", "java.io.IOException: installer reported terminal failure: " + FAILURE);
        RunFiles.write(old.resolve("cli-5.out.exit.json"), exit);
        timing(old, 5, 10, 1);
        RunFiles.write(old.resolve("cli-3.out"), boot());
        timing(old, 3, 5, 0);

        JsonObject observations = new JsonObject();
        observations.addProperty("before", observation(work, current, 1, boot()));
        observations.addProperty("management", observation(work, current, 2, RunFiles.parse(
                "{\"route\":\"absent\",\"deviceSerial\":\"" + DEVICE + "\"}")));
        observations.addProperty("rootAbsence", observation(work, current, 3, RunFiles.parse(
                "{\"schema\":2,\"source\":\"voboost\",\"boot_id\":\"" + BOOT + "\",\"status\":\"ready\",\"data\":{\"root\":\"absent\"}}")));
        observations.addProperty("after", observation(work, current, 4, boot()));
        JsonObject proof = InstallerInstallRejection.prove(work, machine, SESSION, input, observations);
        assertFalse(proof.get("functionalAcceptance").getAsBoolean());
        assertFalse(proof.get("qnxStockVerified").getAsBoolean());
        Path receipt = current.resolve("proof.json");
        RunFiles.write(receipt, proof);
        InstallerInstallRejection.require(work, machine, SESSION, input, receipt);
        assertThrows(IOException.class, () -> InstallerInstallRejection.require(work, machine, "another-session", input, receipt));
        JsonObject stale = observations.deepCopy();
        stale.addProperty("before", work.relativize(old.resolve("cli-3.out")).toString());
        assertThrows(IOException.class, () -> InstallerInstallRejection.prove(work, machine, SESSION, input, stale));
        JsonObject changedBoot = boot();
        changedBoot.addProperty("body", changedBoot.get("body").getAsString() + "{\"operation\":\"install\"}\n");
        RunFiles.write(current.resolve("cli-4.out"), changedBoot);
        assertThrows(IOException.class, () -> InstallerInstallRejection.require(work, machine, SESSION, input, receipt));
    }

    private static String preflight() {
        return row(1, "info", "Connecting to the head unit over USB")
                + row(2, "info", "Connected to the head unit")
                + row(3, "info", "Verifying the installation package")
                + row(4, "info", "Removing Voboost and restoring the head unit");
    }

    private static JsonObject boot() {
        JsonObject boot = new JsonObject();
        boot.addProperty("schemaVersion", 1);
        boot.addProperty("serial", DEVICE);
        boot.addProperty("body", "bootCompleted=1\nbootId=" + BOOT + "\nenforcing=Enforcing\noperation:\n");
        return boot;
    }

    private static String observation(Path work, Path current, int index, JsonObject value) throws Exception {
        Path output = current.resolve("cli-" + index + ".out");
        RunFiles.write(output, value);
        timing(current, index, 20 + index, 0);
        return work.relativize(output).toString();
    }

    private static void timing(Path work, int index, int start, int exit) throws Exception {
        JsonObject timing = RunFiles.parse("{\"schemaVersion\":1,\"status\":\"exited\",\"scope\":\"launch-through-exit-observation\"}");
        timing.addProperty("startedAt", "2026-11-27T09:46:%02d.000Z".formatted(start));
        timing.addProperty("exitedAt", "2026-11-27T09:46:%02d.500Z".formatted(start));
        timing.addProperty("exit", exit);
        RunFiles.write(work.resolve("cli-" + index + ".out.timing.json"), timing);
    }

    private static String row(int seq, String level, String message) {
        return "{\"schemaVersion\":1,\"sequence\":" + seq + ",\"timestamp\":\"2026-11-27T09:46:22.068Z\","
                + "\"source\":{\"kind\":\"installer\",\"id\":\"desktop\"},\"level\":\"" + level
                + "\",\"component\":\"installer\",\"message\":\"" + message + "\",\"fields\":{}}\n";
    }
}
