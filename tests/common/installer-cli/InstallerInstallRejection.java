package ru.voboost.tests.installer.cli;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import ru.voboost.tests.RunFiles;

/** Retained rejection before clean Android installation, with QNX stock state still unresolved. */
public final class InstallerInstallRejection {
    private static final Pattern INSTALL_OUTPUT = Pattern.compile("cli-([1-9][0-9]{0,5})\\.out");
    private static final String BINARY = "candidate/volume/Voboost Installer.app/Contents/MacOS/voboost-installer";
    private static final List<String> OBSERVATIONS = List.of("before", "management", "rootAbsence", "after");
    private static final int LOG_LIMIT = 32 * 1024 * 1024;

    public record FailedAttempt(String diagnostic, List<Path> files) {}

    private record OriginalAttempt(FailedAttempt failure, Path stdout, String log, Instant exitedAt) {}

    /** Verifies the original attempt without drawing conclusions about later guest state. */
    public static FailedAttempt readFailedAttempt(Path work, Path check, JsonObject input) throws IOException {
        return originalAttempt(work, check, input).failure();
    }

    public static JsonObject prove(Path work, String machine, String session, JsonObject input,
            JsonObject observations) throws IOException {
        try {
            return check(work, machine, session, input, observations);
        } catch (IllegalArgumentException | IllegalStateException | NullPointerException error) {
            throw new IOException("pre-admission installation evidence malformed", error);
        }
    }

    private static JsonObject check(Path work, String machine, String session, JsonObject input,
            JsonObject observations) throws IOException {
        Path lane = work.getParent();
        Path check = lane.getParent();
        require("installer".equals(lane.getFileName().toString())
                && check.getFileName().toString().matches("check-[0-9]+")
                && work.getFileName().toString().matches("session-[0-9]+"));
        JsonObject report = RunFiles.read(check.resolve("report.json"));
        JsonObject result = report.getAsJsonObject("lanes").getAsJsonObject("installer");
        String boot = text(input, "priorBoot"), device = text(input, "device");
        require("first".equals(text(input, "phase")) && InstallerDriver.emulator(device)
                && boot.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                && "failed".equals(text(report, "status")) && "failed".equals(text(result, "status"))
                && "true".equals(String.valueOf(result.get("cluster")))
                && "test".equals(text(result, "stage")) && machine.equals(text(result, "machine"))
                && session.equals(text(result, "session")) && text(report, "manifest").equals(text(input, "manifest")));

        OriginalAttempt attempt = originalAttempt(work, check, input);
        Path stdout = attempt.stdout();
        require(attempt.log().length() <= 16_384);
        String failure = InstallMonitor.legacyStockReadbackFailure(attempt.log());
        require(failure != null);

        require(observations.keySet().equals(Set.copyOf(OBSERVATIONS)));
        var files = new ArrayList<Path>();
        Instant lastExit = attempt.exitedAt();
        for (String name : OBSERVATIONS) {
            Path file = evidence(work, text(observations, name));
            require(INSTALL_OUTPUT.matcher(file.getFileName().toString()).matches()
                    && !file.getParent().equals(stdout.getParent())
                    && (files.isEmpty() || file.getParent().equals(files.get(0).getParent())));
            JsonObject observedTiming = RunFiles.read(sibling(work, file, file.getFileName() + ".timing.json"), 4096);
            checkTiming(observedTiming, 0);
            require(!instant(observedTiming, "startedAt").isBefore(lastExit));
            lastExit = instant(observedTiming, "exitedAt");
            files.add(file);
        }
        checkBoot(RunFiles.read(files.get(0), 4096), boot, device);
        JsonObject status = RunFiles.read(files.get(1), 16384);
        require(device.equals(text(status, "deviceSerial")) && "absent".equals(text(status, "route")));
        JsonObject root = RunFiles.read(files.get(2), 16384);
        require(number(root, "schema", 2) && "voboost".equals(text(root, "source"))
                && "ready".equals(text(root, "status")) && boot.equals(text(root, "boot_id"))
                && "absent".equals(text(root.getAsJsonObject("data"), "root")));
        checkBoot(RunFiles.read(files.get(3), 4096), boot, device);

        JsonObject proof = new JsonObject();
        proof.addProperty("schemaVersion", 1);
        proof.addProperty("kind", "installer-install-rejected-before-android-admission");
        proof.addProperty("functionalAcceptance", false);
        proof.addProperty("qnxStockVerified", false);
        proof.addProperty("manifest", text(input, "manifest"));
        proof.addProperty("device", device);
        proof.addProperty("bootId", boot);
        proof.addProperty("diagnostic", failure);
        proof.add("observations", observations.deepCopy());
        return proof;
    }

    private static OriginalAttempt originalAttempt(Path work, Path check, JsonObject input) throws IOException {
        String manifest = text(input, "manifest"), boot = text(input, "priorBoot"), device = text(input, "device");
        require("first".equals(text(input, "phase")) && manifest.matches("[0-9a-f]{64}")
                && InstallerDriver.emulator(device) && boot.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
        JsonObject process = input.getAsJsonObject("process");
        JsonArray command = new JsonArray();
        List.of(check.resolve(BINARY).toString(), "--install", "--device", device).forEach(command::add);
        require(command.equals(process.get("command")));
        Path stdout = evidence(work, text(process, "stdout"));
        Path stderr = evidence(work, text(process, "stderr"));
        var outputName = INSTALL_OUTPUT.matcher(stdout.getFileName().toString());
        require(outputName.matches() && Files.size(stdout) == 0 && Files.size(stderr) <= LOG_LIMIT);
        int index = Integer.parseInt(outputName.group(1));
        require(index >= 5 && stderr.equals(stdout.resolveSibling("cli-" + index + ".err")));
        String log = Files.readString(stderr);
        require(log.endsWith("\n"));
        String failure = InstallMonitor.retainedTerminalFailure(manifest, boot, log);
        require(failure != null);
        String diagnostic = "installer reported terminal failure: " + failure;
        Path exitFile = sibling(work, stdout, "cli-" + index + ".out.exit.json");
        JsonObject exit = RunFiles.read(exitFile, 4096);
        require(exit.keySet().equals(Set.of("schemaVersion", "command", "exit", "acceptanceVerified", "baseLifecycle", "diagnostic"))
                && number(exit, "schemaVersion", 1) && number(exit, "exit", 1) && command.equals(exit.get("command"))
                && "false".equals(String.valueOf(exit.get("acceptanceVerified"))) && "failed".equals(text(exit, "baseLifecycle"))
                && ("java.io.IOException: " + diagnostic).equals(text(exit, "diagnostic")));

        Path timingFile = sibling(work, stdout, "cli-" + index + ".out.timing.json");
        JsonObject timing = RunFiles.read(timingFile, 4096);
        checkTiming(timing, 1);
        // install() reads this fixed boot observation immediately before dispatching --install.
        Path prior = sibling(work, stdout, "cli-" + (index - 2) + ".out");
        Path priorTimingFile = sibling(work, prior, prior.getFileName() + ".timing.json");
        JsonObject priorTiming = RunFiles.read(priorTimingFile, 4096);
        checkTiming(priorTiming, 0);
        require(!instant(priorTiming, "exitedAt").isAfter(instant(timing, "startedAt")));
        checkBoot(RunFiles.read(prior, 4096), boot, device);

        var files = List.of(stdout, stderr, exitFile, timingFile, prior, priorTimingFile);
        return new OriginalAttempt(new FailedAttempt(diagnostic, files), stdout, log, instant(timing, "exitedAt"));
    }

    public static void require(Path work, String machine, String session, JsonObject input, Path receipt) throws IOException {
        JsonObject proof = RunFiles.read(receipt, 8192);
        require(proof.has("observations") && proof.get("observations").isJsonObject());
        require(proof.equals(prove(work, machine, session, input, proof.getAsJsonObject("observations"))));
    }

    static void checkBoot(JsonObject envelope, String boot, String device) throws IOException {
        require(envelope.keySet().equals(Set.of("schemaVersion", "serial", "body")) && number(envelope, "schemaVersion", 1)
                && device.equals(text(envelope, "serial"))
                && ("bootCompleted=1\nbootId=" + boot + "\nenforcing=Enforcing\noperation:\n").equals(text(envelope, "body")));
    }

    private static void checkTiming(JsonObject timing, int exit) throws IOException {
        require(number(timing, "schemaVersion", 1) && number(timing, "exit", exit)
                && "exited".equals(text(timing, "status")) && "launch-through-exit-observation".equals(text(timing, "scope"))
                && instant(timing, "exitedAt").isAfter(instant(timing, "startedAt")));
    }

    private static Instant instant(JsonObject json, String field) throws IOException {
        try { return Instant.parse(text(json, field)); }
        catch (java.time.format.DateTimeParseException error) { throw new IOException("invalid process time", error); }
    }

    private static Path sibling(Path work, Path current, String name) throws IOException {
        return evidence(work, work.relativize(current.resolveSibling(name)).toString());
    }

    private static Path evidence(Path work, String name) throws IOException {
        Path relative = Path.of(name);
        Path file = work.resolve(relative).normalize();
        require(!relative.isAbsolute() && file.startsWith(work) && file.getNameCount() == work.getNameCount() + 2
                && file.getParent().getFileName().toString().matches("observations-[0-9a-f-]{36}")
                && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && file.equals(file.toRealPath()));
        return file;
    }

    private static boolean number(JsonObject object, String field, int expected) {
        return Integer.toString(expected).equals(String.valueOf(object.get(field)));
    }

    private static String text(JsonObject object, String field) throws IOException {
        var value = object.get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IOException("pre-admission installation field missing: " + field);
        return value.getAsString();
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("installation rejection before Android admission unproved");
    }

    private InstallerInstallRejection() {}
}
