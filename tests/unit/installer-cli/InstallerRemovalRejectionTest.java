package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class InstallerRemovalRejectionTest {
    private static final String BOOT = "11111111-1111-4111-8111-111111111111";
    private static final String MANIFEST = "a".repeat(64);
    private static JsonObject input() throws Exception {
        return RunFiles.parse("{\"manifest\":\"" + MANIFEST + "\",\"device\":\"emulator-5574\",\"phase\":\"failed-install-cleanup\",\"priorBoot\":\"" + BOOT
            + "\",\"process\":{\"command\":[\"/installer\",\"--emulator-check\",\"/request.json\",\"--device\",\"emulator-5574\",\"--candidate\",\"/installer\"]}}");
    }
    private static JsonObject report() throws Exception {
        return RunFiles.parse("{\"operation\":\"install\",\"phase\":\"install-complete\",\"outcome\":\"complete\",\"transactionId\":\""+MANIFEST+"\",\"bootId\":\""+BOOT+"\"}");
    }
    private static JsonObject timing() throws Exception {
        return RunFiles.parse("{\"schemaVersion\":1,\"startedAt\":\"2026-11-13T18:50:24Z\",\"exitedAt\":\"2026-11-13T18:50:26Z\",\"monotonicElapsedNanos\":2000000000,\"scope\":\"launch-through-exit-observation\",\"status\":\"exited\",\"exit\":1}");
    }
    private static String stderr() throws Exception {
        JsonObject row = RunFiles.parse("{\"schemaVersion\":1,\"source\":{\"kind\":\"installer\",\"id\":\"desktop\"},\"level\":\"error\",\"message\":\"Emulator acceptance failed: Cluster provisioning is missing; signed removal cannot be verified\"}");
        return row + "\n";
    }

    @Test void rejectsOnlyTheExactAbsentPreparationWithoutClaimingRemoval() throws Exception {
        JsonObject attempt = input();
        attempt.addProperty("phase", "preparation");
        attempt.getAsJsonObject("process").add("command",
                com.google.gson.JsonParser.parseString("[\"/installer\",\"--uninstall\",\"--device\",\"emulator-5574\"]"));
        String diagnostic = "Uninstall failed: QNX absence unknown: no retained signed removal proof and no protected stock observation route; Android policy remains unproved";
        String transcript = stderr().replace("Emulator acceptance failed: Cluster provisioning is missing; signed removal cannot be verified", diagnostic);
        JsonObject absence = RunFiles.parse("{\"schema\":2,\"source\":\"voboost\",\"status\":\"ready\",\"boot_id\":\""
                + BOOT + "\",\"data\":{\"root\":\"absent\"}}");
        var proof = InstallerRemovalRejection.proveAbsentPreparation(attempt, new JsonObject(), BOOT,
                "", transcript, timing(), Path.of("/installer"), absence);
        InstallerRemovalRejection.require(proof, attempt);
        assertFalse(proof.get("functionalAcceptance").getAsBoolean());
        assertFalse(proof.has("qnxAbsent"));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                report(), BOOT, "", transcript, timing(), Path.of("/installer"), absence));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "receipt", transcript, timing(), Path.of("/installer"), absence));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "", transcript, timing(), Path.of("/other-installer"), absence));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "", transcript + stderr(), timing(), Path.of("/installer"), absence));
        JsonObject successfulExit = timing(); successfulExit.addProperty("exit", 0);
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "", transcript, successfulExit, Path.of("/installer"), absence));
        JsonObject otherPhase = attempt.deepCopy(); otherPhase.addProperty("phase", "final");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(otherPhase,
                new JsonObject(), BOOT, "", transcript, timing(), Path.of("/installer"), absence));
        JsonObject otherCommand = attempt.deepCopy();
        otherCommand.getAsJsonObject("process").getAsJsonArray("command").add("--force");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(otherCommand,
                new JsonObject(), BOOT, "", transcript, timing(), Path.of("/installer"), absence));
        JsonObject otherBoot = absence.deepCopy(); otherBoot.addProperty("boot_id", "22222222-2222-4222-8222-222222222222");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "", transcript, timing(), Path.of("/installer"), otherBoot));
        JsonObject installed = absence.deepCopy(); installed.getAsJsonObject("data").addProperty("root", "present");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.proveAbsentPreparation(attempt,
                new JsonObject(), BOOT, "", transcript, timing(), Path.of("/installer"), installed));
    }

    @Test void onlyKnownPreAdmissionRejectionCanReleaseTheAttempt() throws Exception {
        var proof = InstallerRemovalRejection.prove(input(), report(), BOOT, "", stderr(), timing());
        assertFalse(proof.get("functionalAcceptance").getAsBoolean());
        InstallerRemovalRejection.require(proof, input());
        for (String field : java.util.List.of("exit", "status", "scope", "exitedAt")) {
            JsonObject bad = timing(); bad.remove(field);
            assertThrows(Exception.class, () -> InstallerRemovalRejection.prove(input(), report(), BOOT, "", stderr(), bad));
        }
        JsonObject removed = report(); removed.addProperty("operation", "uninstall");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.prove(input(), removed, BOOT, "", stderr(), timing()));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.prove(input(), report(), BOOT, "receipt", stderr(), timing()));
        assertThrows(Exception.class, () -> InstallerRemovalRejection.prove(input(), report(), "22222222-2222-4222-8222-222222222222", "", stderr(), timing()));
        assertFalse(InstallerRemovalRejection.reported(stderr().replace("Cluster provisioning is missing", "Transport failed")));
    }

    @Test void retainsSuccessfulInstallWhenDelegatedUninstallCouldNotTakeTheLock() throws Exception {
        JsonObject attempt = input();
        attempt.addProperty("phase", "final");
        String expected = "Emulator acceptance failed: Cluster provisioning is missing; signed removal cannot be verified";
        String locked = "Uninstall failed: another installer process owns the selected device transaction";
        String child = stderr().replace(expected, locked);
        String parent = stderr().replace(expected, "Emulator acceptance failed: selected installer uninstall failed");

        assertFalse(InstallerRemovalRejection.reported(parent));
        assertFalse(InstallerRemovalRejection.reported(parent + child));
        var proof = InstallerRemovalRejection.prove(attempt, report(), BOOT, "", child + parent, timing());
        assertEquals(locked, proof.get("diagnostic").getAsString());
        assertFalse(proof.get("functionalAcceptance").getAsBoolean());
        JsonObject changed = report();
        changed.addProperty("operation", "uninstall");
        assertThrows(Exception.class, () -> InstallerRemovalRejection.prove(
                attempt, changed, BOOT, "", child + parent, timing()));
    }
}
