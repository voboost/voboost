package ru.voboost.tests;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Set;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.MachineInstance;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.VoyemuClient;

/** Retains the prior owner until this session proves both guests are stock. */
final class StockFixtureQualification {
    static final String RETIRED = "retired-failed";
    private final Path owner;
    private final JsonObject previous;
    private final String previousSession;
    private final String manifest;
    private final String fixturePackage;
    /** Digest of the rebuilt instance a runtime-fault replacement registered; null for a fixture replacement. */
    private final String replacementInstance;

    private StockFixtureQualification(Path owner, JsonObject previous, String previousSession, String manifest,
            String fixturePackage, String replacementInstance) {
        this.owner = owner;
        this.previous = previous;
        this.previousSession = previousSession;
        this.manifest = manifest;
        this.fixturePackage = fixturePackage;
        this.replacementInstance = replacementInstance;
    }

    static StockFixtureQualification reserve(Path owner, JsonObject previous, JsonObject next, String manifest,
            VoyemuClient client, String profile) throws IOException {
        Path oldWork = canonicalWork(previous);
        if (!previous.equals(RunFiles.read(oldWork.resolve("run.json")))) {
            throw new IOException("retired fixture owner and run differ");
        }
        var retired = RunFiles.read(oldWork.resolve("retirement.json"));
        if (!new JsonPrimitive(1).equals(retired.get("schemaVersion"))
                || !previous.get("machine").equals(retired.get("machine"))
                || !previous.get("runId").equals(retired.get("runId"))
                || !new JsonPrimitive(RETIRED).equals(retired.get("disposition"))
                || !new JsonPrimitive("FAILED").equals(retired.get("acceptance"))
                || !new JsonPrimitive("retained").equals(retired.get("operationResolution"))
                || !flag(retired, "baselineRequired") || retired.has("stop") == retired.has("replacement")) {
            throw new IOException("invalid retired fixture disposition");
        }
        String previousSession;
        String fixturePackage = null;
        String replacementInstance = null;
        if (retired.has("replacement")) {
            var replacement = object(retired, "replacement");
            if (replacement.keySet().equals(Set.of("previousSessionId", "package"))) {
                fixturePackage = text(replacement, "package");
                InstallerDriver.fixtureBasename(fixturePackage);
                previousSession = text(replacement, "previousSessionId");
            } else if (replacement.keySet().equals(Set.of("previousSessionId", "previousManifestSha256", "manifestSha256"))) {
                previousSession = text(replacement, "previousSessionId");
                replacementInstance = text(replacement, "manifestSha256");
                String retainedInstance = text(replacement, "previousManifestSha256");
                if (!MachineInstance.digest(replacementInstance) || !MachineInstance.digest(retainedInstance)
                        || retainedInstance.equals(replacementInstance)) {
                    throw new IOException("invalid replaced machine disposition");
                }
                // The registration is stale when the machine moved on again: nothing may start on it.
                MachineInstance current = MachineInstance.current(Path.of(previous.get("machine").getAsString()));
                if (!replacementInstance.equals(current.manifestSha256())) {
                    throw new IOException("BLOCKED: the machine changed after its replacement was registered"
                            + " (registered Voyemu manifest " + replacementInstance + ", now " + current.manifestSha256()
                            + "); register the current instance again");
                }
            } else {
                throw new IOException("invalid replacement fixture disposition");
            }
        } else {
            var stop = object(retired, "stop");
            var cleanup = object(stop, "cleanup");
            if (!flag(stop, "accepted") || !flag(cleanup, "verified")
                    || !flag(cleanup, "supervisor_endpoint_closed") || !flag(cleanup, "supervisor_lock_released")) {
                throw new IOException("retired fixture requires its verified session stop");
            }
            previousSession = text(stop, "session_id");
        }
        if (!previousSession.matches("[0-9a-f]{32}")) throw new IOException("invalid retired session identity");

        Path attempt = owner.resolveSibling("stock-qualification-" + previous.get("runId").getAsString() + ".json");
        if (Files.exists(attempt, LinkOption.NOFOLLOW_LINKS)) {
            var retained = RunFiles.read(attempt);
            var run = object(retained, "run");
            if (!retained.keySet().equals(Set.of("schemaVersion", "previousRunId", "manifest", "run"))
                    || !new JsonPrimitive(1).equals(retained.get("schemaVersion"))
                    || !previous.get("runId").equals(retained.get("previousRunId"))
                    || !new JsonPrimitive(manifest).equals(retained.get("manifest"))
                    || !new JsonPrimitive("starting").equals(run.get("state"))) {
                throw new IOException("stock qualification requires the same retained candidate and attempt");
            }
            Path retainedWork = canonicalWork(run);
            var completed = run.deepCopy();
            completed.addProperty("state", "complete");
            var local = RunFiles.read(retainedWork.resolve("run.json"));
            if (!completed.equals(local)) {
                var localIdentity = local.deepCopy();
                var state = localIdentity.get("state");
                localIdentity.addProperty("state", "starting");
                if (client == null || profile == null || state == null || !run.equals(localIdentity)
                        || !Set.of(new JsonPrimitive("starting"), new JsonPrimitive("ready"),
                            new JsonPrimitive("operation")).contains(state)) {
                    throw new IOException("stock qualification requires reconciliation of " + retainedWork);
                }
                reconcile(retainedWork, completed, manifest, previousSession, client, profile);
            }
        }

        var reservation = new JsonObject();
        reservation.addProperty("schemaVersion", 1);
        reservation.add("previousRunId", previous.get("runId"));
        reservation.addProperty("manifest", manifest);
        reservation.add("run", next.deepCopy());
        RunFiles.write(attempt, reservation);
        return new StockFixtureQualification(owner, previous, previousSession, manifest, fixturePackage, replacementInstance);
    }

    private static void reconcile(Path work, JsonObject completed, String manifest, String previousSession,
            VoyemuClient client, String profile) throws IOException {
        if (Files.exists(work.resolve("gui-owner.json"), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("stock qualification contains unexpected GUI work");
        Path operationsPath = work.resolve("operations");
        if (!Files.isDirectory(operationsPath, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("stock qualification has lost its operation journal");
        try (var operations = Files.list(RunFiles.directory(operationsPath))) {
            for (Path operation : operations.toList()) {
                if (!operation.getFileName().toString().equals("000001"))
                    throw new IOException("stock qualification contains unexpected operations");
                var record = RunFiles.read(operation.resolve("operation.json"));
                var input = object(record, "input");
                if (!completed.get("runId").equals(record.get("runId"))
                        || !new JsonPrimitive("REBOOT").equals(record.get("kind"))
                        || !new JsonPrimitive("stock-policy-witness").equals(input.get("phase"))
                        || !new JsonPrimitive(manifest).equals(input.get("manifest"))) {
                    throw new IOException("stock qualification contains an unrelated operation");
                }
            }
        }
        Path sessionWork = work.resolve("session");
        if (Files.exists(sessionWork, LinkOption.NOFOLLOW_LINKS)) {
            RunFiles.directory(sessionWork);
            try (var journal = Files.list(sessionWork)) {
                if (journal.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).anyMatch(path ->
                        !path.getFileName().toString().matches("start|reboot-[1-9][0-9]*|stop(?:-[1-9][0-9]*)?"))) {
                    throw new IOException("stock qualification contains unexpected session inputs");
                }
            }
        }
        var cleanup = new JsonObject();
        cleanup.addProperty("schemaVersion", 1);
        cleanup.add("runId", completed.get("runId"));
        if (Files.exists(sessionWork.resolve("start/dispatch"), LinkOption.NOFOLLOW_LINKS)) {
            reconcileSession(sessionWork, completed, previousSession, client, profile, cleanup);
        } else {
            if (!new JsonPrimitive("starting").equals(RunFiles.read(work.resolve("run.json")).get("state")))
                throw new IOException("stock qualification has lost its start journal");
            cleanup.addProperty("outcome", "start-not-dispatched");
        }
        RunFiles.write(work.resolve("stock-qualification-cleanup.json"), cleanup);
        RunFiles.write(work.resolve("run.json"), completed);
    }

    private static void reconcileSession(Path sessionWork, JsonObject completed, String previousSession,
            VoyemuClient client, String profile, JsonObject cleanup) throws IOException {
        try {
            Path machine = Path.of(completed.get("machine").getAsString());
            OwnedSession session;
            try {
                session = OwnedSession.resume(client, profile, machine, sessionWork);
            } catch (OwnedSession.NotStarted rejected) {
                cleanup.addProperty("outcome", "start-rejected");
                return;
            }
            if (previousSession.equals(session.session().id()))
                throw new IOException("stock qualification cannot stop the retired session");
            session.close();
            cleanup.addProperty("sessionId", session.session().id());
            cleanup.addProperty("outcome", "stop-verified");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("stock qualification recovery interrupted", interrupted);
        }
    }

    String manifest() {
        return manifest;
    }

    String fixturePackage() {
        return fixturePackage;
    }

    void requirePreviousOwner() throws IOException {
        if (!previous.equals(RunFiles.read(owner))) throw new IOException("retired fixture owner changed");
    }

    void requireNewSession(String session) throws IOException {
        if (previousSession.equals(session)) throw new IOException("stock proof belongs to the retired session");
    }

    /** A runtime-fault replacement admits only the session Voyemu started on its registered instance. */
    void requireCurrentInstance(String manifestSha256) throws IOException {
        if (replacementInstance == null) return;
        if (manifestSha256 == null) {
            throw new IOException("BLOCKED: the start receipt of the new session states no machine manifest digest");
        }
        if (!replacementInstance.equals(manifestSha256)) {
            throw new IOException("BLOCKED: the new session does not run on the registered replacement instance"
                    + " (registered Voyemu manifest " + replacementInstance + ", reported " + manifestSha256 + ")");
        }
    }

    void publish(JsonObject run, String session, Path evidence) throws IOException {
        requirePreviousOwner();
        requireNewSession(session);
        Path work = canonicalWork(run);
        var proof = new JsonObject();
        proof.addProperty("schemaVersion", 1);
        proof.add("previousRunId", previous.get("runId"));
        proof.add("runId", run.get("runId"));
        proof.addProperty("sessionId", session);
        proof.addProperty("manifest", manifest);
        proof.addProperty("evidence", work.relativize(evidence).toString());
        RunFiles.write(work.resolve("stock-qualification.json"), proof);
        RunFiles.write(owner, run);
    }

    private static Path canonicalWork(JsonObject record) throws IOException {
        if (!(record.get("work") instanceof JsonPrimitive value) || !value.isString())
            throw new IOException("stock qualification work is missing");
        Path path = Path.of(value.getAsString());
        if (!path.isAbsolute() || !path.toRealPath().equals(path))
            throw new IOException("stock qualification requires canonical work");
        return RunFiles.directory(path);
    }

    private static JsonObject object(JsonObject source, String field) throws IOException {
        if (!(source.get(field) instanceof JsonObject value))
            throw new IOException("stock qualification record lacks " + field);
        return value;
    }

    private static String text(JsonObject source, String field) throws IOException {
        if (!(source.get(field) instanceof JsonPrimitive value) || !value.isString())
            throw new IOException("retired fixture record lacks " + field);
        return value.getAsString();
    }

    private static boolean flag(JsonObject source, String field) {
        return new JsonPrimitive(true).equals(source.get(field));
    }
}
