package ru.voboost.tests.installer.cli;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import ru.voboost.tests.RunFiles;

/** Verifies stock Android observations captured under an existing emulator owner. */
public final class AndroidStockBaseline {
    private static final List<String> CHECKS = List.of("root", "app-data", "init-file", "package", "app-op",
            "mounts", "processes", "init-services", "localization-overlays", "policy");
    private static final Set<String> ENVELOPE = Set.of("schemaVersion", "serial", "body");
    private static final List<String> REPORT = List.of("schemaVersion", "bootId", "checks");
    private static final List<String> CHECK = List.of("name", "absent");

    private AndroidStockBaseline() {}

    /** The selected boot and every absence check except loaded policy were confirmed. */
    public static final class PolicyUnproved extends IOException {
        private PolicyUnproved() {
            super("Android stock absence unproved for policy");
        }
    }

    /** Requires the original successful stdout from each fixed host-driver request. */
    public static void require(String serial, String bootId, String before, String absence, String after)
            throws IOException {
        if (!InstallerDriver.emulator(serial) || bootId == null
                || !bootId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new IOException("Android stock baseline requires an exact emulator serial and boot");
        }
        requireBoot(before, bootId, serial, "before");
        boolean policyProved = requireAbsence(absence, bootId, serial);
        requireBoot(after, bootId, serial, "after");
        if (!policyProved) {
            throw new PolicyUnproved();
        }
    }

    private static void requireBoot(String output, String bootId, String serial, String boundary) throws IOException {
        try {
            InstallerInstallRejection.checkBoot(readOutput(output), bootId, serial);
        } catch (IOException invalid) {
            throw new IOException("Android must be ready, Enforcing and operation-free on the selected boot "
                    + boundary + " the stock observation", invalid);
        }
    }

    private static boolean requireAbsence(String output, String bootId, String serial) throws IOException {
        JsonObject envelope = readOutput(output);
        if (!envelope.keySet().equals(ENVELOPE) || !"1".equals(String.valueOf(envelope.get("schemaVersion")))
                || !new JsonPrimitive(serial).equals(envelope.get("serial"))
                || !(envelope.get("body") instanceof JsonPrimitive body) || !body.isString()
                || body.getAsString().length() > 4096) {
            throw new IOException("Android stock absence observation envelope differs");
        }

        String observed = body.getAsString();
        JsonObject report = RunFiles.parse(observed);
        if (!observed.equals(report + "\n") || !List.copyOf(report.keySet()).equals(REPORT)
                || !"1".equals(String.valueOf(report.get("schemaVersion")))
                || !new JsonPrimitive(bootId).equals(report.get("bootId"))
                || !report.get("checks").isJsonArray() || report.getAsJsonArray("checks").size() != CHECKS.size()) {
            throw new IOException("Android stock absence report is incomplete or belongs to another boot");
        }

        var checks = report.getAsJsonArray("checks");
        boolean policyProved = true;
        for (int index = 0; index < CHECKS.size(); index++) {
            String surface = CHECKS.get(index);
            if (!(checks.get(index) instanceof JsonObject check) || !List.copyOf(check.keySet()).equals(CHECK)
                    || !new JsonPrimitive(surface).equals(check.get("name"))
                    || !(check.get("absent") instanceof JsonPrimitive absent) || !absent.isBoolean()) {
                throw new IOException("Android stock absence check differs for " + surface);
            }
            if (surface.equals("policy")) {
                policyProved = absent.getAsBoolean();
            } else if (!absent.getAsBoolean()) {
                throw new IOException("Android stock absence unproved for " + surface);
            }
        }
        return policyProved;
    }

    static JsonObject readOutput(String output) throws IOException {
        if (output == null || output.length() > 8192 || !output.startsWith("{") || !output.endsWith("}\n")
                || output.indexOf('\n') != output.length() - 1 || output.indexOf('\r') >= 0) {
            throw new IOException("stock observation stdout must contain one bounded JSON record");
        }
        return RunFiles.parse(output);
    }
}
