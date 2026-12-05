package ru.voboost.tests.installer.cli;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import ru.voboost.tests.RunFiles;

/** Recognizes audited host rejections that occur before removal admission. */
public final class InstallerRemovalRejection {
    private static final String PROVISIONING = "Emulator acceptance failed: Cluster provisioning is missing; signed removal cannot be verified";
    private static final String LOCKED = "Uninstall failed: another installer process owns the selected device transaction";
    private static final String DELEGATE_FAILED = "Emulator acceptance failed: selected installer uninstall failed";
    private static final String ABSENT_PREPARATION = "Uninstall failed: QNX absence unknown: no retained signed removal proof and no protected stock observation route; Android policy remains unproved";
    private static final Set<String> FIELDS = Set.of("schemaVersion", "kind", "manifest", "device", "bootId", "diagnostic", "functionalAcceptance");
    private static final Set<String> PREPARATION_FIELDS = Set.of("schemaVersion", "kind", "manifest", "device", "bootId", "diagnostic", "functionalAcceptance", "retainedBinary", "androidAbsence");

    public static boolean reported(String stderr) throws IOException {
        String diagnostic = reason(stderr);
        return diagnostic != null && !ABSENT_PREPARATION.equals(diagnostic);
    }

    private static String reason(String stderr) throws IOException {
        var errors = new ArrayList<String>();
        for (String line : stderr.lines().filter(value -> !value.isBlank()).toList()) {
            JsonObject row = RunFiles.parse(line);
            if ("error".equals(text(row, "level"))) {
                JsonObject source = row.getAsJsonObject("source");
                if (source == null || !"installer".equals(text(source, "kind"))
                        || !"desktop".equals(text(source, "id"))) return null;
                errors.add(text(row, "message"));
                if (errors.size() > 2) return null;
            }
        }
        if (errors.equals(List.of(PROVISIONING))) return PROVISIONING;
        if (errors.equals(List.of(LOCKED, DELEGATE_FAILED))) return LOCKED;
        if (errors.equals(List.of(ABSENT_PREPARATION))) return ABSENT_PREPARATION;
        return null;
    }

    private static boolean matchesPhase(String reason, JsonObject input) throws IOException {
        String phase = text(input, "phase");
        return PROVISIONING.equals(reason) && "failed-install-cleanup".equals(phase)
                || LOCKED.equals(reason) && Set.of("failed-install-cleanup", "cycle", "updated", "final").contains(phase);
    }

    public static JsonObject prove(JsonObject input, JsonObject nativeReport, String boot,
            String stdout, String stderr, JsonObject timing) throws IOException {
        var command = input.getAsJsonObject("process").getAsJsonArray("command");
        String diagnostic = reason(stderr);
        if (!matchesPhase(diagnostic, input) || command == null || command.size() != 7
                || !"--candidate".equals(command.get(5).getAsString())
                || !java.nio.file.Path.of(command.get(6).getAsString()).isAbsolute()
                || !"--emulator-check".equals(command.get(1).getAsString())
                || !"--device".equals(command.get(3).getAsString())
                || !text(input, "device").equals(command.get(4).getAsString())
                || !failedProcess(stdout, timing)
                || !boot.equals(text(input, "priorBoot")) || !boot.equals(text(nativeReport, "bootId"))
                || !"install".equals(text(nativeReport, "operation"))
                || !"install-complete".equals(text(nativeReport, "phase"))
                || !"complete".equals(text(nativeReport, "outcome"))
                || !text(input, "manifest").equals(text(nativeReport, "transactionId"))) {
            throw new IOException("removal was not proven rejected before admission");
        }
        var proof = receipt(input, boot, diagnostic);
        require(proof, input);
        return proof;
    }

    /** The absent-product branch refused before the protected stock policy probe. */
    public static JsonObject proveAbsentPreparation(JsonObject input, JsonObject nativeReport, String boot,
            String stdout, String stderr, JsonObject timing, Path retainedBinary, JsonObject androidAbsence)
            throws IOException {
        if (!ABSENT_PREPARATION.equals(reason(stderr)) || !nativeReport.isEmpty()
                || !failedProcess(stdout, timing)) {
            throw new IOException("absent preparation removal was not proven rejected before admission");
        }
        var proof = receipt(input, boot, ABSENT_PREPARATION);
        proof.addProperty("retainedBinary", retainedBinary.toString());
        proof.add("androidAbsence", androidAbsence.deepCopy());
        require(proof, input);
        return proof;
    }

    private static boolean failedProcess(String stdout, JsonObject timing) throws IOException {
        return stdout.isEmpty() && "1".equals(String.valueOf(timing.get("schemaVersion")))
                && "1".equals(String.valueOf(timing.get("exit"))) && "exited".equals(text(timing, "status"))
                && "launch-through-exit-observation".equals(text(timing, "scope"))
                && Instant.parse(text(timing, "exitedAt")).isAfter(Instant.parse(text(timing, "startedAt")));
    }

    private static JsonObject receipt(JsonObject input, String boot, String diagnostic) {
        JsonObject proof = new JsonObject();
        proof.addProperty("schemaVersion", 1);
        proof.addProperty("kind", "installer-uninstall-rejected");
        proof.addProperty("functionalAcceptance", false);
        proof.addProperty("bootId", boot);
        proof.addProperty("diagnostic", diagnostic);
        for (String key : Set.of("device", "manifest")) proof.add(key, input.get(key).deepCopy());
        return proof;
    }

    public static void require(JsonObject proof, JsonObject input) throws IOException {
        String diagnostic = text(proof, "diagnostic");
        boolean preparation = ABSENT_PREPARATION.equals(diagnostic);
        if (!proof.keySet().equals(preparation ? PREPARATION_FIELDS : FIELDS)
                || !"1".equals(proof.get("schemaVersion").toString())
                || !"installer-uninstall-rejected".equals(text(proof, "kind"))
                || !"false".equals(proof.get("functionalAcceptance").toString())
                || !(preparation ? "preparation".equals(text(input, "phase")) : matchesPhase(diagnostic, input))
                || !InstallerDriver.emulator(text(proof, "device"))
                || !text(proof, "manifest").matches("[0-9a-f]{64}")
                || !text(input, "priorBoot").equals(text(proof, "bootId")))
            throw new IOException("removal rejection receipt differs");
        for (String key : Set.of("device", "manifest"))
            if (!text(input, key).equals(text(proof, key))) throw new IOException("removal rejection identity differs");
        if (preparation) {
            String binary = text(proof, "retainedBinary");
            var command = new com.google.gson.JsonArray();
            for (String argument : List.of(binary, "--uninstall", "--device", text(input, "device"))) command.add(argument);
            JsonObject absence = proof.getAsJsonObject("androidAbsence");
            if (!Path.of(binary).isAbsolute() || !command.equals(input.getAsJsonObject("process").get("command"))
                    || !"2".equals(String.valueOf(absence.get("schema"))) || !"voboost".equals(text(absence, "source"))
                    || !"ready".equals(text(absence, "status")) || !text(proof, "bootId").equals(text(absence, "boot_id"))
                    || !"absent".equals(text(absence.getAsJsonObject("data"), "root"))) {
                throw new IOException("absent preparation command or independent Android proof differs");
            }
        }
    }

    private static String text(JsonObject value, String key) throws IOException {
        var field = value.get(key);
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isString())
            throw new IOException("removal rejection string missing: " + key);
        return field.getAsString();
    }
    private InstallerRemovalRejection() {}
}
