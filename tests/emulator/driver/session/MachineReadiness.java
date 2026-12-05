package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import ru.voboost.tests.RunFiles;

/**
 * Preflight guard for the machine shared state before any scenario starts.
 *
 * <p>It stops the runner early with a readable message when the canonical machine still has a
 * retained owner record or a nonterminal product operation. A nonterminal operation is exactly one
 * whose {@code state} is {@code reserved}, {@code dispatched} or {@code unknown}; that is the same
 * set {@link ru.voboost.tests.ProductRun#resume} treats as a pending operation
 * (tests/emulator/driver/session/ProductRun.java, the {@code reserved/dispatched/unknown} branch),
 * and the opposite of the terminal states {@code verified}, {@code failed-reconciled},
 * {@code not-dispatched} and {@code rejected}.
 *
 * <p>A clean state (no owner record, a {@code complete} owner, or a {@code retired-failed} owner)
 * keeps the previous behaviour: the guard returns and the runner continues.
 */
public final class MachineReadiness {
    /** Owner states that are retained on purpose and must not block a new run. */
    private static final java.util.Set<String> ACCEPTED_OWNER_STATES =
            java.util.Set.of("complete", "retired-failed");
    /** Operation states that are not yet terminal, derived from ProductRun.resume. */
    private static final java.util.Set<String> NONTERMINAL_OPERATION_STATES =
            java.util.Set.of("reserved", "dispatched", "unknown");

    private MachineReadiness() {}

    /** Stops with a clear error when {@code machine} is not free for a new run. */
    public static void requireQuiescent(Path leaseRoot, Path machine, String machineName) throws IOException {
        if (!leaseRoot.isAbsolute() || !machine.isAbsolute())
            throw new IOException("absolute lease root and machine are required for the readiness guard");
        Path canonical = machine.toRealPath();
        if (!Files.isDirectory(canonical))
            throw new IOException("prepared machine directory required: " + machine);
        Path owner = leaseDirectory(leaseRoot, canonical).resolve("owner.json");
        if (Files.notExists(owner, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isRegularFile(owner, LinkOption.NOFOLLOW_LINKS)) {
            throw stop(machineName, canonical, owner, "owner record is not a regular file", null, null, null);
        }
        JsonObject record = RunFiles.read(owner);
        String state = text(record, "state");
        if (state != null && ACCEPTED_OWNER_STATES.contains(state)) return;
        String runId = text(record, "runId");
        String work = text(record, "work");
        Path operation = null;
        String operationId = null, kind = null, operationState = null;
        if (work != null && Path.of(work).isAbsolute()) {
            var pending = pendingOperation(Path.of(work));
            if (pending != null) {
                operation = pending.path();
                operationId = pending.id();
                kind = pending.kind();
                operationState = pending.state();
            }
        }
        String reason = operation == null
                ? "previous machine run is retained and requires reconciliation"
                : "a nonterminal product operation forbids scenario startup";
        throw stop(machineName, canonical, owner, reason, runId, operation, new String[]{operationId, kind, operationState});
    }

    private record Pending(Path path, String id, String kind, String state) {}

    private static Pending pendingOperation(Path work) throws IOException {
        Path operations = work.resolve("operations");
        if (!Files.isDirectory(operations, LinkOption.NOFOLLOW_LINKS)) return null;
        List<Path> directories = new ArrayList<>();
        try (var entries = Files.list(operations)) {
            entries.filter(path -> path.getFileName().toString().matches("[0-9]{6}")
                    && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).forEach(directories::add);
        }
        directories.sort(java.util.Comparator.naturalOrder());
        Pending pending = null;
        for (Path directory : directories) {
            Path file = directory.resolve("operation.json");
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
            JsonObject operation = RunFiles.read(file);
            String state = text(operation, "state");
            Pending recovered = new Pending(file, directory.getFileName().toString(),
                    text(operation, "kind"), state);
            if (state != null && NONTERMINAL_OPERATION_STATES.contains(state)) pending = recovered;
        }
        return pending;
    }

    private static IOException stop(String machineName, Path machine, Path owner, String reason,
            String runId, Path operation, String[] operationFields) {
        String label = machineName == null || machineName.isBlank()
                ? machine.getFileName().toString() : machineName;
        var message = new StringBuilder("BLOCKED: ").append(reason).append('.');
        message.append("\n  machine: ").append(label).append(" (").append(machine).append(')');
        message.append("\n  owner: runId=").append(runId == null ? "unknown" : runId)
                .append(" since=").append(modified(owner))
                .append(" state=").append(stateOrUnknown(owner));
        message.append("\n  ownerPath: ").append(owner);
        if (operation != null) {
            message.append("\n  operation: ").append(operationFields[0])
                    .append(" kind=").append(operationFields[1])
                    .append(" state=").append(operationFields[2]);
            message.append("\n  operationPath: ").append(operation);
        }
        message.append("\n  Resolve the retained state before another run: read it with `emulatorReconcile`"
                + " (`-PcheckRun=check-<id>` plus the original work dir, machine and suite), then close an"
                + " already stopped session with `emulatorStop`, register an operator stop with"
                + " `retireFailedFixture`, or import a legacy owner with `emulatorMigrateOwner`.");
        message.append("\n  Rebuild the machine through its owning tool if it cannot be reconciled:"
                + " `voyemu build ").append(profile(machine)).append("`.");
        return new IOException(message.toString());
    }

    private static String modified(Path owner) {
        try {
            return Files.getLastModifiedTime(owner, LinkOption.NOFOLLOW_LINKS).toInstant().toString();
        } catch (IOException unavailable) {
            return "unknown";
        }
    }

    private static String stateOrUnknown(Path owner) {
        try {
            return text(RunFiles.read(owner), "state");
        } catch (IOException unavailable) {
            return "unknown";
        }
    }

    private static String profile(Path machine) {
        try {
            Path runtime = machine.resolve("runtime.json");
            if (Files.isRegularFile(runtime, LinkOption.NOFOLLOW_LINKS)) {
                String profile = text(RunFiles.read(runtime), "profile");
                if (profile != null && !profile.isBlank()) return profile;
            }
        } catch (IOException unavailable) {
            // Fall through to the machine directory name.
        }
        return machine.getFileName().toString();
    }

    private static String text(JsonObject value, String key) {
        JsonElement field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : null;
    }

    /** The same canonical per-machine lease directory MachineLease.acquire builds, without creating it. */
    static Path leaseDirectory(Path root, Path canonicalMachine) {
        String encoded = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(canonicalMachine.toString().getBytes(StandardCharsets.UTF_8));
        Path directory = root;
        for (int offset = 0; offset < encoded.length(); offset += 64)
            directory = directory.resolve(encoded.substring(offset, Math.min(offset + 64, encoded.length())));
        return directory;
    }
}
