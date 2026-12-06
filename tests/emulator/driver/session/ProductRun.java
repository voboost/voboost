package ru.voboost.tests;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.tests.installer.cli.InstallerInstallRejection;
import ru.voboost.voyemu.MachineInstance;
import ru.voboost.voyemu.MachineLease;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.VoyemuClient;

/** Durable single-writer scope for one product run and its guest mutations. */
public final class ProductRun implements AutoCloseable {
    public enum Kind { INSTALL, UPDATE, UNINSTALL, RESTORE, REBOOT, CONFIGURE }
    /** The installer phase that arms a bounded injection outage on the signed resident before a force reinstall. */
    static final String RUNTIME_FAULT = "degrade-installed-runtime";
    /** The only case that opens {@link #RUNTIME_FAULT}. */
    static final String RUNTIME_FAULT_CASE =
            "ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.reinstallsSignedProductAfterBoundedInjectionFailure";
    /**
     * The only case whose unknown install in the middle of an installer lane is registered as a replaced machine
     * instance: the head unit kept installing the instrument cluster and the installer gave up waiting for it.
     */
    static final String INTERRUPTED_REINSTALL_CASE =
            "ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.reinstallsAfterInterruptedClusterRemoval";
    /** The only installer diagnostic of {@link #INTERRUPTED_REINSTALL_CASE}; the guest outcome stays unresolved. */
    static final String INTERRUPTED_REINSTALL_DIAGNOSTIC = "installer reported terminal failure: Install failed: "
            + "The head unit is still installing the instrument cluster. Rerun Install to check its progress.";
    private static final String REPLACEMENT_SCOPE =
            "replacement requires the unresolved installer runtime fault or the interrupted cluster reinstall";
    private static final Set<String> RETAINED_OWNER_STATES = Set.of(
            "starting", "ready", "operation", StockFixtureQualification.RETIRED);
    private static final Set<String> OWNER_IDENTITY_FIELDS = Set.of("schemaVersion", "runId", "machine", "work");
    private final Path work, owner;
    private final MachineLease lease;
    private final String id;
    private final JsonObject record;
    private OwnedSession session;
    private Operation active;
    private StockFixtureQualification stockQualification;
    private boolean closed, startNotExecuted, guiPending, retirementOnly;
    private boolean failedInstallHistory, failedInstallCleanup;
    private boolean rejectedInstallBeforeAdmission;
    private int sequence;
    private Path failedInstallEvidence;

    private ProductRun(Path work, MachineLease lease, String id, JsonObject record) {
        this.work = work; this.lease = lease; this.id = id; this.record = record;
        owner = lease.directory().resolve("owner.json");
    }

    public static ProductRun open(Path leaseRoot, Path machine, Path work) throws IOException {
        return open(leaseRoot, machine, work, null);
    }

    public static ProductRun openForStockQualification(Path leaseRoot, Path machine, Path work,
            Path selectedReport, String manifest) throws IOException {
        return openForStockQualification(leaseRoot, machine, work, selectedReport, manifest, null, null);
    }

    public static ProductRun openForStockQualification(Path leaseRoot, Path machine, Path work,
            Path selectedReport, String manifest, VoyemuClient client, String profile) throws IOException {
        if (manifest == null || !manifest.matches("[0-9a-f]{64}"))
            throw new IOException("verified candidate manifest identity required");
        return open(leaseRoot, machine, work, selectedReport, manifest, client, profile);
    }

    public synchronized boolean stockQualificationPending() {
        return stockQualification != null;
    }

    public synchronized String replacementFixturePackage() {
        return stockQualification == null ? null : stockQualification.fixturePackage();
    }

    public static ProductRun open(Path leaseRoot, Path machine, Path work, Path selectedReport) throws IOException {
        return open(leaseRoot, machine, work, selectedReport, null, null, null);
    }

    private static ProductRun open(Path leaseRoot, Path machine, Path work, Path selectedReport,
            String manifest, VoyemuClient client, String profile) throws IOException {
        if (!work.isAbsolute() || (selectedReport != null && !selectedReport.isAbsolute()))
            throw new IOException("absolute run and report directories required");
        Path canonicalWork = RunFiles.directory(work).toRealPath();
        if (Files.exists(canonicalWork.resolve("run.json"), LinkOption.NOFOLLOW_LINKS)
                || Files.exists(canonicalWork.resolve("operations"), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("existing run directory requires explicit resume");
        MachineLease lease = MachineLease.acquire(leaseRoot, machine);
        try {
            Path canonicalMachine = machine.toRealPath();
            Path owner = lease.directory().resolve("owner.json");
            Path legacyRoot = selectedReport == null ? null : selectedReport.resolve("machine-locks");
            boolean checkLegacy = legacyRoot != null && Files.notExists(owner, LinkOption.NOFOLLOW_LINKS)
                    && !Files.notExists(legacyRoot, LinkOption.NOFOLLOW_LINKS);
            try (var legacy = checkLegacy ? MachineLease.acquire(legacyRoot, canonicalMachine) : null) {
                JsonObject retired = manifest == null || Files.notExists(owner, LinkOption.NOFOLLOW_LINKS)
                        ? null : RunFiles.read(owner);
                if (retired == null || !validOwner(retired, canonicalMachine)
                        || !new JsonPrimitive(StockFixtureQualification.RETIRED).equals(retired.get("state"))) {
                    requireCompletedOwner(owner, canonicalMachine,
                            "BLOCKED: previous machine run requires reconciliation; ownership retained at ");
                    retired = null;
                }
                if (legacy != null) {
                    requireCompletedOwner(legacy.directory().resolve("owner.json"), canonicalMachine,
                            "BLOCKED: selected report has an unresolved legacy owner; use emulatorMigrateOwner for ");
                }
                String id = UUID.randomUUID().toString();
                JsonObject record = new JsonObject(); record.addProperty("schemaVersion", 1);
                record.addProperty("runId", id); record.addProperty("machine", canonicalMachine.toString());
                record.addProperty("work", canonicalWork.toString()); record.addProperty("state", "starting");
                ProductRun run = new ProductRun(canonicalWork, lease, id, record);
                RunFiles.directory(canonicalWork.resolve("operations"));
                if (retired != null) {
                    RunFiles.write(canonicalWork.resolve("run.json"), record);
                    run.stockQualification = StockFixtureQualification.reserve(owner, retired, record, manifest,
                            client, profile);
                    run.startNotExecuted = true;
                }
                run.persist();
                return run;
            }
        } catch (IOException | RuntimeException failure) {
            try { lease.close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static void requireCompletedOwner(Path path, Path machine, String failure) throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return;
        JsonObject owner = RunFiles.read(path);
        if (!validOwner(owner, machine) || !new JsonPrimitive("complete").equals(owner.get("state")))
            throw new IOException(failure + path);
    }

    private static boolean validOwner(JsonObject record, Path canonicalMachine) {
        if (!record.keySet().equals(Set.of("schemaVersion", "runId", "machine", "work", "state"))
                || !(record.get("schemaVersion") instanceof JsonPrimitive version)
                || !version.isNumber() || !"1".equals(version.getAsString())
                || !new JsonPrimitive(canonicalMachine.toString()).equals(record.get("machine"))) return false;
        for (String key : Set.of("runId", "work", "state")) {
            if (!(record.get(key) instanceof JsonPrimitive value) || !value.isString()) return false;
        }
        return record.get("runId").getAsString().matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                && Path.of(record.get("work").getAsString()).isAbsolute();
    }

    /** Imports an existing machine owner into the workspace lease without replaying the run. */
    public static Path migrateOwner(Path sharedRoot, Path legacyReport, Path machine, Path work)
            throws IOException {
        if (!legacyReport.isAbsolute() || !machine.isAbsolute() || !work.isAbsolute())
            throw new IOException("absolute legacy report, machine and run paths required");
        Path report = legacyReport.toRealPath();
        Path canonicalWork = work.toRealPath();
        Path canonicalMachine = machine.toRealPath();
        Path legacyRoot = report.resolve("machine-locks");
        if (canonicalWork.equals(report) || !canonicalWork.startsWith(report)
                || !Files.isDirectory(legacyRoot, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("retained run and legacy lease must belong to the selected report");
        RunFiles.directory(canonicalWork);
        try (var shared = MachineLease.acquire(sharedRoot, canonicalMachine);
                var legacy = MachineLease.acquire(legacyRoot, canonicalMachine)) {
            JsonObject previous = RunFiles.read(legacy.directory().resolve("owner.json"));
            JsonObject local = RunFiles.read(canonicalWork.resolve("run.json"));
            if (!validOwner(previous, canonicalMachine)
                    || !new JsonPrimitive(canonicalWork.toString()).equals(previous.get("work"))
                    || !validOwner(local, canonicalMachine)
                    || !sameOwnerIdentity(previous, local)
                    || !RETAINED_OWNER_STATES.contains(previous.get("state").getAsString())
                    || !(RETAINED_OWNER_STATES.contains(local.get("state").getAsString())
                            || new JsonPrimitive("complete").equals(local.get("state"))))
                throw new IOException("retained machine owner and run differ or are complete");
            Path owner = shared.directory().resolve("owner.json");
            if (Files.exists(owner, LinkOption.NOFOLLOW_LINKS)) {
                if (!previous.equals(RunFiles.read(owner)))
                    throw new IOException("shared lease already has a different machine owner");
            } else {
                RunFiles.write(owner, previous);
            }
            return owner;
        }
    }

    private static boolean sameOwnerIdentity(JsonObject first, JsonObject second) {
        return OWNER_IDENTITY_FIELDS.stream().allMatch(key -> first.get(key).equals(second.get(key)));
    }

    /** Reopen the same run for observation and reconciliation, never to replay its dispatched input. */
    public static ProductRun resume(Path leaseRoot, Path machine, Path work) throws IOException {
        return resume(leaseRoot, machine, work, false);
    }

    /** Observation/import only; cannot dispatch product commands or start/stop a session. */
    public static ProductRun resumeForRetirement(Path leaseRoot, Path machine, Path work)
            throws IOException {
        return resume(leaseRoot, machine, work, true);
    }

    private static ProductRun resume(Path leaseRoot, Path machine, Path work,
            boolean retirementOnly) throws IOException {
        Path canonicalWork = work.toRealPath();
        RunFiles.directory(canonicalWork);
        MachineLease lease = MachineLease.acquire(leaseRoot, machine);
        try {
            if (!retirementOnly && Files.exists(canonicalWork.resolve("retirement.json"),
                    LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("retired failed fixture requires a verified fresh baseline");
            }
            JsonObject record = RunFiles.read(lease.directory().resolve("owner.json"));
            JsonObject local = RunFiles.read(canonicalWork.resolve("run.json"));
            Path guiOwner = canonicalWork.resolve("gui-owner.json");
            if (Files.exists(guiOwner, LinkOption.NOFOLLOW_LINKS)) {
                requireCompletedGui(canonicalWork, RunFiles.read(guiOwner), record.get("runId"));
            }

            if (!local.keySet().equals(Set.of("schemaVersion", "runId", "machine", "work", "state")))
                throw new IOException("invalid retained local run shape");
            if (!record.keySet().equals(Set.of("schemaVersion", "runId", "machine", "work", "state"))
                    || !record.get("runId").isJsonPrimitive() || !record.getAsJsonPrimitive("runId").isString()
                    || !record.get("runId").getAsString().matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                throw new IOException("invalid retained run identity");
            if (!sameOwnerIdentity(record, local)) throw new IOException("retained run identities differ");
            if (!record.get("machine").isJsonPrimitive() || !record.getAsJsonPrimitive("machine").isString()
                    || !machine.toRealPath().toString().equals(record.get("machine").getAsString())
                    || !record.get("work").isJsonPrimitive() || !record.getAsJsonPrimitive("work").isString()
                    || !canonicalWork.toString().equals(record.get("work").getAsString())
                    || !record.get("schemaVersion").isJsonPrimitive() || !record.getAsJsonPrimitive("schemaVersion").isNumber()
                    || !"1".equals(record.get("schemaVersion").getAsString())
                    || !record.get("state").isJsonPrimitive() || !record.getAsJsonPrimitive("state").isString()
                    || !(retirementOnly ? RETAINED_OWNER_STATES
                            : Set.of("starting", "ready", "operation"))
                            .contains(record.get("state").getAsString()))
                throw new IOException("retained run scope differs or is already complete");
            ProductRun run = new ProductRun(canonicalWork, lease, record.get("runId").getAsString(), record);
            run.retirementOnly = retirementOnly;
            java.util.List<Path> operations;
            try (var entries = Files.list(canonicalWork.resolve("operations"))) { operations = entries.sorted().toList(); }
            for (Path directory : operations) {
                if (!directory.getFileName().toString().matches("[0-9]{6}") || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("invalid retained operation directory");
                if (Integer.parseInt(directory.getFileName().toString()) != run.sequence + 1)
                    throw new IOException("retained operation history is incomplete");
                if (run.active != null) throw new IOException("nonterminal operation has later descendants");
                if (run.rejectedInstallBeforeAdmission) throw new IOException("rejected initial install has descendants");
                JsonObject operation = RunFiles.read(directory.resolve("operation.json"));
                Set<String> base = Set.of("schemaVersion", "runId", "sessionId", "kind", "input", "state");
                Set<String> verified = Set.of("schemaVersion", "runId", "sessionId", "kind", "input", "state", "evidence");
                if (!operation.keySet().equals(base) && !operation.keySet().equals(verified))
                    throw new IOException("retained operation shape differs");
                if (!operation.get("schemaVersion").isJsonPrimitive() || !operation.getAsJsonPrimitive("schemaVersion").isNumber()
                        || !"1".equals(operation.get("schemaVersion").getAsString()))
                    throw new IOException("retained operation schema differs");
                if (!run.id.equals(operation.get("runId").getAsString()) || !operation.get("sessionId").isJsonPrimitive()
                        || !operation.getAsJsonPrimitive("sessionId").isString()
                        || !operation.get("sessionId").getAsString().matches("[0-9a-f]{32}")
                        || !operation.has("input") || !operation.get("input").isJsonObject())
                    throw new IOException("retained product operation identity differs");
                Kind.valueOf(operation.get("kind").getAsString());
                String state = operation.get("state").getAsString();
                if (!Set.of("reserved", "dispatched", "unknown", "verified", "failed-reconciled", "not-dispatched", "rejected").contains(state))
                    throw new IOException("retained product operation state differs");
                if (state.equals("verified") || state.equals("failed-reconciled") || state.equals("rejected")) {
                    if (!operation.has("evidence") || !operation.get("evidence").isJsonArray()
                            || operation.getAsJsonArray("evidence").isEmpty()) throw new IOException("terminal evidence missing");
                    for (var entry : operation.getAsJsonArray("evidence")) {
                        if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) throw new IOException("invalid terminal evidence");
                        Path relative = Path.of(entry.getAsString());
                        Path file = canonicalWork.resolve(relative).normalize();
                        if (relative.isAbsolute() || !file.startsWith(canonicalWork) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                                || !file.toRealPath().startsWith(canonicalWork)) throw new IOException("terminal evidence scope differs");
                    }
                }
                Kind kind = Kind.valueOf(operation.get("kind").getAsString());
                if (run.failedInstallCleanup && kind != Kind.UNINSTALL) {
                    throw new IOException("failed install has a non-cleanup descendant");
                }
                if (state.equals("rejected")) {
                    Path proof = run.evidence(operation.getAsJsonArray("evidence").get(0).getAsString());
                    if (kind == Kind.INSTALL && run.sequence == 0) {
                        run.requireInstallRejection(operation, proof);
                        run.rejectedInstallBeforeAdmission = true;
                    } else if (kind == Kind.UNINSTALL) {
                        ru.voboost.tests.installer.cli.InstallerRemovalRejection.require(
                                RunFiles.read(proof), operation.getAsJsonObject("input"));
                    } else {
                        throw new IOException("unexpected pre-admission rejection kind or sequence");
                    }
                }
                if (state.equals("failed-reconciled")) {
                    if (kind != Kind.INSTALL && kind != Kind.UPDATE) {
                        throw new IOException("only installation may have failed reconciliation");
                    }
                    Path proof = run.evidence(operation.getAsJsonArray("evidence").get(0).getAsString());
                    ru.voboost.tests.installer.cli.FailedInstallReconciliation.require(
                            RunFiles.read(proof), operation.getAsJsonObject("input"));
                    run.failedInstallEvidence = proof;
                    run.failedInstallHistory = true;
                    run.failedInstallCleanup = true;
                } else if (kind == Kind.UNINSTALL && state.equals("verified")) {
                    if (run.failedInstallCleanup) {
                        ru.voboost.tests.installer.cli.FailedInstallReconciliation.requireNormalCleanup(
                                run.evidence(operation.getAsJsonArray("evidence").get(0).getAsString()),
                                operation.getAsJsonObject("input"));
                    }
                    run.failedInstallCleanup = false;
                }
                if (Set.of("reserved", "dispatched", "unknown").contains(state)) {

                    Operation pending = run.new Operation(directory.resolve("operation.json"), operation);
                    pending.recovered = true;
                    pending.dispatched = !state.equals("reserved");
                    run.active = pending;
                }
                run.sequence = Math.max(run.sequence, Integer.parseInt(directory.getFileName().toString()));
            }
            return run;
        } catch (IOException | RuntimeException failure) {
            try { lease.close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            if (failure instanceof RuntimeException) throw new IOException("malformed retained run", failure);
            throw failure;
        }
    }

    public synchronized boolean isStoppedStartupRejection() throws IOException {
        if (!retirementOnly || active == null || !active.recovered || active.kind() != Kind.CONFIGURE
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))
                || !new JsonPrimitive("startup-rejection").equals(active.input().get("phase"))) {
            return false;
        }
        var report = RunFiles.read(requireFailedAgentsReport(active.value.get("sessionId")));
        int failures = 0;
        for (var entry : report.getAsJsonArray("cases")) {
            var test = entry.getAsJsonObject();
            if (new JsonPrimitive("ru.voboost.tests.agents.AgentSettingsSections."
                    + "keepsTheSavedStartupModeWhenTheDeviceRejectsTheChange").equals(test.get("id"))
                    && new JsonPrimitive("failed").equals(test.get("status"))
                    && new JsonPrimitive("agents").equals(test.get("role"))) {
                failures++;
            }
        }
        if (failures != 1) throw new IOException("matching failed startup rejection not found");
        return true;
    }

    /** Registers an already completed operator stop; never resolves product operations as PASS. */
    public synchronized Path importExistingStop(OwnedSession stopped) throws IOException {
        if (closed || !retirementOnly || active == null || !active.recovered
                || !"unknown".equals(active.value.get("state").getAsString())
                || Files.exists(work.resolve("gui-owner.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("retirement requires an unknown install or its unknown cleanup");
        }
        JsonObject input = active.input();
        boolean initial = initialInstall(input);
        boolean startup = isStoppedStartupRejection();
        if (!initial && !startup && (!failedInstallHistory || active.kind() != Kind.UNINSTALL
                || !new JsonPrimitive("failed-install-cleanup").equals(input.get("phase")))) {
            throw new IOException("retirement requires an unknown initial install or failed-install cleanup");
        }

        JsonObject stop = stopped.retainedStopProof(Path.of(record.get("machine").getAsString()),
                work.resolve("session"));
        if (!active.value.get("sessionId").getAsString().equals(stop.get("session_id").getAsString())) {
            throw new IOException("retained stop belongs to another product session");
        }

        JsonArray diagnostics = new JsonArray();
        if (!initial && !startup) {
            diagnostics.add(work.relativize(failedInstallEvidence.toRealPath()).toString());
        }
        diagnostics.add(work.relativize(active.path.toRealPath()).toString());
        if (!initial && input.has("process")) {
            JsonObject process = input.getAsJsonObject("process");
            for (String key : java.util.List.of("stdout", "stderr")) {
                diagnostics.add(work.relativize(evidence(process.get(key).getAsString())).toString());
            }
        }
        JsonObject disposition = retirementDisposition();
        if (initial) disposition.addProperty("report", requireInitialInstallFailure(input, diagnostics).toString());
        if (startup) disposition.addProperty("report", requireFailedAgentsReport(active.value.get("sessionId")).toString());
        disposition.add("stop", stop);
        disposition.add("diagnostics", diagnostics);
        return writeRetirement(disposition);
    }

    public synchronized Path importInterruptedPreparationStop(OwnedSession stopped) throws IOException {
        if (closed || !retirementOnly || active == null || !active.recovered
                || active.kind() != Kind.INSTALL
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))
                || !new JsonPrimitive("first").equals(active.input().get("phase"))
                || Files.exists(work.resolve("gui-owner.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("interrupted installation retirement scope differs");
        }
        var input = active.input();
        var session = active.value.get("sessionId");
        Path lane = work.getParent();
        Path check = lane == null ? null : lane.getParent();
        if (check == null || !"agents".equals(lane.getFileName().toString())
                || !check.getFileName().toString().matches("check-[0-9]+")
                || !work.getFileName().toString().matches("session-[0-9]+")) {
            throw new IOException("interrupted installation requires a managed agents lane");
        }
        Path reportFile = check.resolve("report.json");
        JsonObject report = RunFiles.read(reportFile);
        JsonObject failure = report.getAsJsonObject("lanes").getAsJsonObject("agents");
        if (!new JsonPrimitive(1).equals(report.get("schemaVersion"))
                || !new JsonPrimitive("failed").equals(report.get("status"))
                || !new JsonPrimitive("failed").equals(failure.get("status"))
                || !new JsonPrimitive("prepare").equals(failure.get("stage"))
                || !new JsonPrimitive("ru.voboost.tests.installer.cli.CliProcess$ScopeExpired: CLI protocol scope expired")
                        .equals(failure.get("diagnostic"))
                || !record.get("machine").equals(failure.get("machine"))
                || !record.get("work").equals(failure.get("sessionWork"))
                || !session.equals(failure.get("session"))
                || !input.get("manifest").equals(report.get("manifest"))) {
            throw new IOException("interrupted installation does not match its failed report");
        }
        var cases = java.util.stream.StreamSupport.stream(report.getAsJsonArray("cases").spliterator(), false)
                .map(JsonElement::getAsJsonObject)
                .filter(test -> new JsonPrimitive("agents").equals(test.get("role"))).toList();
        if (cases.isEmpty() || cases.stream().anyMatch(test -> !new JsonPrimitive("not-run").equals(test.get("status"))))
            throw new IOException("interrupted preparation has dispatched agent tests");
        var process = input.getAsJsonObject("process");
        var command = new JsonArray();
        java.util.List.of(check.resolve("candidate/volume/Voboost Installer.app/Contents/MacOS/voboost-installer").toString(),
                "--install", "--device", input.get("device").getAsString()).forEach(command::add);
        if (!command.equals(process.get("command")))
            throw new IOException("retained installer command differs");
        Path output = evidence(process.get("stdout").getAsString());
        Path timing = evidence(work.relativize(output.resolveSibling(output.getFileName() + ".timing.json")).toString());
        var measured = RunFiles.read(timing);
        if (!new JsonPrimitive(1).equals(measured.get("schemaVersion"))
                || !new JsonPrimitive("interrupted").equals(measured.get("status"))
                || !new JsonPrimitive("launch-through-termination-observation").equals(measured.get("scope"))
                || !new JsonPrimitive(137).equals(measured.get("exit")))
            throw new IOException("installer interruption has no observed termination");
        JsonObject stop = stopped.retainedStopProof(Path.of(record.get("machine").getAsString()), work.resolve("session"));
        if (!session.equals(stop.get("session_id"))) throw new IOException("operator stop belongs to another session");
        var result = retirementDisposition();
        result.addProperty("report", reportFile.toString());
        result.add("stop", stop);
        var diagnostics = new JsonArray();
        diagnostics.add(work.relativize(active.path).toString());
        diagnostics.add(work.relativize(timing).toString());
        result.add("diagnostics", diagnostics);
        return writeRetirement(result);
    }

    /** Records a failed fixture install after an operator replaces the disposable machine. */
    public synchronized Path retireRebuiltFixture() throws IOException {
        if (closed || !retirementOnly || active == null || !active.recovered
                || active.kind() != Kind.CONFIGURE
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))
                || Files.exists(work.resolve("gui-owner.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("replacement requires an unresolved test fixture installation");
        }
        var input = active.input();
        if (!new JsonPrimitive("fixture-install").equals(input.get("phase")))
            throw new IOException("replacement requires an unresolved test fixture installation");
        var packageName = fixtureField(input, "package");
        InstallerDriver.fixtureBasename(packageName);
        Path fixtureFile = Path.of(fixtureField(input, "owner"));
        if (!fixtureFile.isAbsolute() || !fixtureFile.normalize().startsWith(work))
            throw new IOException("retained fixture owner is outside this run");
        fixtureFile = evidence(work.relativize(fixtureFile.normalize()).toString());
        var fixture = RunFiles.read(fixtureFile);
        var previousSession = active.value.get("sessionId");
        if (!new JsonPrimitive(1).equals(fixture.get("schemaVersion"))
                || !new JsonPrimitive("installing").equals(fixture.get("state"))
                || !new JsonPrimitive(false).equals(fixture.get("initialPresent"))
                || !previousSession.equals(fixture.get("sessionId"))
                || !new JsonPrimitive(packageName).equals(fixture.get("package"))
                || !new JsonPrimitive(fixtureField(input, "device")).equals(fixture.get("serial"))
                || !new JsonPrimitive(fixtureField(input, "priorBoot")).equals(fixture.get("initialBoot"))) {
            throw new IOException("fixture installation owner differs from the unresolved operation");
        }
        Path reportFile = requireFailedAgentsReport(previousSession);
        var replacement = new JsonObject();
        replacement.add("previousSessionId", previousSession);
        replacement.addProperty("package", packageName);
        var diagnostics = new JsonArray();
        diagnostics.add(work.relativize(active.path).toString());
        diagnostics.add(work.relativize(fixtureFile).toString());
        var disposition = retirementDisposition();
        disposition.addProperty("report", reportFile.toString());
        disposition.add("replacement", replacement);
        disposition.add("diagnostics", diagnostics);
        return writeRetirement(disposition);
    }

    /** True when the retained unknown operation is the installer runtime fault and its check report failed on that case. */
    public synchronized boolean retainsRuntimeFault() throws IOException {
        if (!retirementOnly || active == null || !active.recovered || active.kind() != Kind.CONFIGURE
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))
                || !new JsonPrimitive(RUNTIME_FAULT).equals(active.input().get("phase"))) return false;
        requireFailedInstallerReport(RUNTIME_FAULT_CASE, null);
        return true;
    }

    /**
     * True when the retained unknown operation is the install of {@link #INTERRUPTED_REINSTALL_CASE} in the middle of
     * an installer lane. Like the runtime fault it is registered only for another machine instance, so its failed
     * report and the original installer attempt must state that exact terminal failure first. The first install of a
     * lane stays with {@link #importExistingStop}.
     */
    public synchronized boolean retainsInterruptedReinstall() throws IOException {
        if (closed || !retirementOnly || !interruptedReinstallRetained()) return false;
        interruptedReinstallEvidence(new JsonArray());
        return true;
    }

    /**
     * Registers a fault that only a replaced machine instance retires — the installer runtime fault or the
     * interrupted cluster reinstall — after the machine at the same canonical path became another Voyemu instance.
     * The retained session must be stopped with a verified Voyemu stop receipt, and the manifest digest of its start
     * receipt must differ from the digest of the manifest now at the path. A changed digest is no proof of a rebuild
     * by itself: the stock qualification of the next run still has to observe both guests stock before the owner is
     * replaced. The operation keeps its unknown outcome.
     */
    public synchronized Path retireRebuiltRuntime(OwnedSession stopped) throws IOException {
        ReplacedFault fault = requireReplacedFault();
        Path machine = Path.of(record.get("machine").getAsString());
        JsonElement session = active.value.get("sessionId");
        JsonObject stop = stopped.retainedStopProof(machine, work.resolve("session"));
        if (!session.equals(stop.get("session_id"))) throw new IOException("replacement stop belongs to another session");
        String retained = stopped.machineManifestSha256();
        if (retained == null) {
            throw new IOException("the start receipt of the retained session states no machine manifest digest;"
                    + " a rebuilt instance cannot be told from the retained one");
        }
        MachineInstance current;
        try {
            current = MachineInstance.current(machine);
        } catch (IOException unusable) {
            throw new IOException("the machine at the retained path has no usable manifest: " + unusable.getMessage(), unusable);
        }
        if (retained.equals(current.manifestSha256())) {
            // Builds of one profile differ in their image digests; a byte-identical rebuild is indistinguishable here
            // and needs a machine at another path, which is another lease.
            throw new IOException("BLOCKED: the machine at this path is the instance the retained session ran on"
                    + " (Voyemu manifest " + retained + "); rebuild it before admission, or build it at another path"
                    + " when the rebuild reproduces the same manifest");
        }
        var replacement = new JsonObject();
        replacement.add("previousSessionId", session);
        replacement.addProperty("previousManifestSha256", retained);
        replacement.addProperty("manifestSha256", current.manifestSha256());
        var disposition = retirementDisposition();
        disposition.addProperty("report", fault.report().toString());
        disposition.add("replacement", replacement);
        disposition.add("diagnostics", fault.diagnostics());
        Path file = work.resolve("retirement.json");
        return Files.exists(file, LinkOption.NOFOLLOW_LINKS)
                ? refreshRuntimeReplacement(file, disposition) : writeRetirement(disposition);
    }

    /** A later registration of the same stopped failure may only move the admitted instance digest forward. */
    private Path refreshRuntimeReplacement(Path file, JsonObject disposition) throws IOException {
        JsonObject existing = RunFiles.read(file);
        try {
            JsonObject before = existing.getAsJsonObject("replacement"), after = disposition.getAsJsonObject("replacement");
            if (!existing.get("runId").equals(disposition.get("runId"))
                    || !before.get("previousSessionId").equals(after.get("previousSessionId"))
                    || !before.get("previousManifestSha256").equals(after.get("previousManifestSha256"))
                    || !MachineInstance.digest(before.get("manifestSha256").getAsString())
                    || !existing.get("report").equals(disposition.get("report"))
                    || !existing.get("diagnostics").equals(disposition.get("diagnostics"))) {
                throw new IOException("existing retirement disposition differs");
            }
        } catch (IllegalStateException | ClassCastException | NullPointerException error) {
            throw new IOException("existing retirement disposition differs", error);
        }
        RunFiles.write(file, disposition);
        record.addProperty("state", StockFixtureQualification.RETIRED);
        persist();
        closed = true;
        lease.close();
        return file;
    }

    /** The failed check report and the retained evidence of the fault the active unknown operation is. */
    private record ReplacedFault(Path report, JsonArray diagnostics) {}

    /** The retained unknown operation must be one of the faults that only a replaced machine instance retires. */
    private ReplacedFault requireReplacedFault() throws IOException {
        if (closed || !retirementOnly || active == null || !active.recovered
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))
                || Files.exists(work.resolve("gui-owner.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException(REPLACEMENT_SCOPE);
        }
        var diagnostics = new JsonArray();
        diagnostics.add(work.relativize(active.path).toString());
        if (active.kind() == Kind.CONFIGURE && new JsonPrimitive(RUNTIME_FAULT).equals(active.input().get("phase"))) {
            if (active.input().has("process")) {
                JsonObject process = active.input().getAsJsonObject("process");
                for (String key : java.util.List.of("stdout", "stderr")) {
                    diagnostics.add(work.relativize(evidence(process.get(key).getAsString())).toString());
                }
            }
            return new ReplacedFault(requireFailedInstallerReport(RUNTIME_FAULT_CASE, null), diagnostics);
        }
        if (interruptedReinstallRetained()) {
            return new ReplacedFault(interruptedReinstallEvidence(diagnostics), diagnostics);
        }
        throw new IOException(REPLACEMENT_SCOPE);
    }

    /** The retained unknown install is the interrupted cluster reinstall only in the middle of its installer lane. */
    private boolean interruptedReinstallRetained() throws IOException {
        if (active == null || !active.recovered || active.kind() != Kind.INSTALL
                || !new JsonPrimitive("unknown").equals(active.value.get("state"))) return false;
        JsonObject input = active.input();
        return new JsonPrimitive("first").equals(input.get("phase")) && !initialInstall(input);
    }

    /**
     * Binds the retained operation to its failed case without replaying anything: the report must name
     * {@link #INTERRUPTED_REINSTALL_CASE} as the only installer case that reported that terminal failure, and the
     * original installer attempt — packaged command, empty stdout, exit receipt, ordered timing and prior boot
     * observation — must state the same failure. Nothing is concluded about the guest.
     */
    private Path interruptedReinstallEvidence(JsonArray diagnostics) throws IOException {
        Path reportFile = requireFailedInstallerReport(INTERRUPTED_REINSTALL_CASE, INTERRUPTED_REINSTALL_DIAGNOSTIC);
        ru.voboost.tests.installer.cli.InstallerInstallRejection.FailedAttempt attempt;
        try {
            attempt = ru.voboost.tests.installer.cli.InstallerInstallRejection.readFailedAttempt(work,
                    work.getParent().getParent(), active.input());
        } catch (IOException | IllegalArgumentException | IllegalStateException | NullPointerException unproved) {
            throw new IOException("interrupted cluster reinstall has no proved original installer attempt", unproved);
        }
        if (!INTERRUPTED_REINSTALL_DIAGNOSTIC.equals(attempt.diagnostic())) {
            throw new IOException("retained installer attempt reported another terminal failure: " + attempt.diagnostic());
        }
        attempt.files().forEach(file -> diagnostics.add(work.relativize(file).toString()));
        return reportFile;
    }

    /**
     * The failed check report of the installer lane that owns the retained operation. The fault case must be the only
     * failed installer case or, with {@code reportedFailure}, the only failed case that reported that exact diagnostic:
     * earlier cases of the lane may have failed on their own terminal operations.
     */
    private Path requireFailedInstallerReport(String failedCase, String reportedFailure) throws IOException {
        Path lane = work.getParent();
        Path check = lane == null ? null : lane.getParent();
        JsonElement previousSession = active.value.get("sessionId");
        if (check == null || !"installer".equals(lane.getFileName().toString())
                || !check.getFileName().toString().matches("check-[0-9]+")
                || !work.getFileName().toString().matches("session-[0-9]+")) {
            throw new IOException("replacement requires the owning failed installer report");
        }
        Path reportFile = check.resolve("report.json");
        JsonObject report;
        try {
            report = RunFiles.read(reportFile);
        } catch (IOException unreadable) {
            throw new IOException("replacement requires the owning failed installer report: " + unreadable.getMessage(), unreadable);
        }
        try {
            var result = report.getAsJsonObject("lanes").getAsJsonObject("installer");
            if (!new JsonPrimitive(1).equals(report.get("schemaVersion"))
                    || !new JsonPrimitive("failed").equals(report.get("status"))
                    || !new JsonPrimitive("failed").equals(result.get("status"))
                    || !new JsonPrimitive("test").equals(result.get("stage"))
                    || !record.get("machine").equals(result.get("machine"))
                    || !record.get("work").equals(result.get("sessionWork"))
                    || !previousSession.equals(result.get("session"))
                    || !active.input().get("manifest").equals(report.get("manifest"))) {
                throw new IOException("replacement does not match the retained failed installer lane");
            }
            int failed = 0;
            for (JsonElement entry : report.getAsJsonArray("cases")) {
                var test = entry.getAsJsonObject();
                if (!new JsonPrimitive("installer").equals(test.get("role"))
                        || !new JsonPrimitive("failed").equals(test.get("status"))
                        || reportedFailure != null && !new JsonPrimitive(reportedFailure).equals(test.get("diagnostic"))) {
                    continue;
                }
                if (!new JsonPrimitive(failedCase).equals(test.get("id"))) {
                    throw new IOException(reportedFailure == null
                            ? "another installer case failed in the retained report"
                            : "another installer case reported the interrupted cluster reinstall");
                }
                ++failed;
            }
            if (failed != 1) {
                throw new IOException(reportedFailure == null
                        ? "matching failed runtime fault case not found"
                        : "matching failed interrupted cluster reinstall case not found");
            }
        } catch (IllegalStateException | ClassCastException | NullPointerException error) {
            throw new IOException("invalid retained failed installer report", error);
        }
        return reportFile;
    }

    private Path requireFailedAgentsReport(JsonElement previousSession) throws IOException {
        Path lane = work.getParent();
        Path check = lane.getParent();
        if (check == null || !"agents".equals(lane.getFileName().toString())
                || !check.getFileName().toString().matches("check-[0-9]+")
                || !work.getFileName().toString().matches("session-[0-9]+")) {
            throw new IOException("replacement requires the owning failed agents report");
        }
        Path reportFile = check.resolve("report.json");
        var report = RunFiles.read(reportFile);
        try {
            var result = report.getAsJsonObject("lanes").getAsJsonObject("agents");
            if (!new JsonPrimitive(1).equals(report.get("schemaVersion"))
                    || !new JsonPrimitive("failed").equals(report.get("status"))
                    || !new JsonPrimitive("failed").equals(result.get("status"))
                    || !new JsonPrimitive("test").equals(result.get("stage"))
                    || !record.get("machine").equals(result.get("machine"))
                    || !record.get("work").equals(result.get("sessionWork"))
                    || !previousSession.equals(result.get("session"))) {
                throw new IOException("replacement does not match the retained failed agents lane");
            }
        } catch (IllegalStateException | ClassCastException | NullPointerException error) {
            throw new IOException("invalid retained failed agents report", error);
        }
        return reportFile;
    }

    private static String fixtureField(JsonObject source, String key) throws IOException {
        if (!(source.get(key) instanceof JsonPrimitive value) || !value.isString() || value.getAsString().isBlank())
            throw new IOException("retained fixture operation lacks " + key);
        return value.getAsString();
    }

    private JsonObject retirementDisposition() {
        var disposition = new JsonObject();
        disposition.addProperty("schemaVersion", 1);
        disposition.addProperty("runId", id);
        disposition.addProperty("machine", record.get("machine").getAsString());
        disposition.addProperty("disposition", StockFixtureQualification.RETIRED);
        disposition.addProperty("acceptance", "FAILED");
        disposition.addProperty("operationResolution", "retained");
        disposition.addProperty("baselineRequired", true);
        return disposition;
    }

    private Path writeRetirement(JsonObject disposition) throws IOException {
        Path file = work.resolve("retirement.json");
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!RunFiles.read(file).equals(disposition)) {
                throw new IOException("existing retirement disposition differs");
            }
        } else {
            RunFiles.write(file, disposition);
        }
        record.addProperty("state", StockFixtureQualification.RETIRED);
        persist();
        closed = true;
        lease.close();
        return file;
    }

    /** The first install of a lane: nothing of the product preceded it, or only the verified preparation removal did. */
    private boolean initialInstall(JsonObject install) throws IOException {
        return active.kind() == Kind.INSTALL && new JsonPrimitive("first").equals(install.get("phase"))
                && (sequence == 1 || followsVerifiedPreparationRemoval(install));
    }

    private boolean followsVerifiedPreparationRemoval(JsonObject install) throws IOException {
        if (sequence != 2) return false;
        JsonObject previous = RunFiles.read(work.resolve("operations/000001/operation.json"));
        JsonObject input = previous.getAsJsonObject("input");
        return new JsonPrimitive("UNINSTALL").equals(previous.get("kind"))
                && new JsonPrimitive("verified").equals(previous.get("state"))
                && new JsonPrimitive("preparation").equals(input.get("phase"))
                && active.value.get("sessionId").equals(previous.get("sessionId"))
                && install.get("manifest").equals(input.get("manifest"))
                && install.get("device").equals(input.get("device"));
    }

    private Path requireInitialInstallFailure(JsonObject input, JsonArray diagnostics) throws IOException {
        Path lane = work.getParent();
        Path check = lane.getParent();
        String role = lane.getFileName().toString();
        if (check == null || !Set.of("installer", "agents").contains(role)
                || !check.getFileName().toString().matches("check-[0-9]+")
                || !work.getFileName().toString().matches("session-[0-9]+")) {
            throw new IOException("retirement requires the owning failed emulator check report");
        }
        try {
            Path reportFile = check.resolve("report.json");
            JsonObject report = RunFiles.read(reportFile);
            JsonObject result = report.getAsJsonObject("lanes").getAsJsonObject(role);
            boolean preparation = "agents".equals(role);
            if (!new JsonPrimitive(1).equals(report.get("schemaVersion"))
                    || !new JsonPrimitive("failed").equals(report.get("status"))
                    || !new JsonPrimitive("failed").equals(result.get("status"))
                    || !new JsonPrimitive(preparation ? "prepare" : "test").equals(result.get("stage"))
                    || !input.get("manifest").equals(report.get("manifest"))
                    || !record.get("machine").equals(result.get("machine"))
                    || !active.value.get("sessionId").equals(result.get("session"))) {
                throw new IOException("retained initial installation did not match its failed report");
            }
            var attempt = InstallerInstallRejection.readFailedAttempt(work, check, input);
            var cases = java.util.stream.StreamSupport.stream(report.getAsJsonArray("cases").spliterator(), false)
                    .map(JsonElement::getAsJsonObject)
                    .filter(test -> new JsonPrimitive(role).equals(test.get("role")))
                    .toList();
            boolean matchingFailure = preparation
                    ? new JsonPrimitive("java.io.IOException: " + attempt.diagnostic()).equals(result.get("diagnostic"))
                            && !cases.isEmpty() && cases.stream().allMatch(test -> new JsonPrimitive("not-run").equals(test.get("status")))
                    : cases.stream().filter(test -> new JsonPrimitive("failed").equals(test.get("status")))
                            .filter(test -> new JsonPrimitive(attempt.diagnostic()).equals(test.get("diagnostic"))).count() == 1;
            if (!matchingFailure) {
                throw new IOException("retained initial installation terminal failure is missing from the report");
            }
            attempt.files().forEach(file -> diagnostics.add(work.relativize(file).toString()));
            return reportFile;
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException error) {
            throw new IOException("malformed retained initial installation failure", error);
        }
    }

    private static Path requireCompletedGui(Path work, JsonObject gui, JsonElement runId) throws IOException {
        JsonElement version = gui.get("schemaVersion");
        if (!gui.keySet().equals(Set.of("schemaVersion", "runId", "sessionId", "scope", "state", "evidence"))
                || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()
                || !"1".equals(version.getAsString()) || !java.util.Objects.equals(runId, gui.get("runId"))
                || !"complete".equals(gui.get("state").getAsString())) {
            throw new IOException("BLOCKED: retained GUI owner requires native app/device read-only reconciliation; generic resume cannot replay it");
        }
        Path scope = work.resolve(gui.get("scope").getAsString()).toRealPath();
        Path evidence = work.resolve(gui.get("evidence").getAsString()).toRealPath();
        if (Path.of(gui.get("scope").getAsString()).isAbsolute() || Path.of(gui.get("evidence").getAsString()).isAbsolute()
                || scope.equals(work) || !scope.startsWith(work) || !Files.isDirectory(scope)
                || !evidence.startsWith(scope) || !Files.isRegularFile(evidence)) {
            throw new IOException("retained GUI evidence differs");
        }
        return scope;
    }

    /** A native app can outlive its launcher. Pending GUI ownership forbids guest shutdown and generic resume. */
    public synchronized void beginGui(Path scope) throws IOException {
        requireAdmitted();
        requireIdle();
        Path canonical = scope.toRealPath();
        Path ownerFile = work.resolve("gui-owner.json");
        if (guiPending || rejectedInstallBeforeAdmission || session == null || session.cleanupVerified()
                || canonical.equals(work) || !canonical.startsWith(work) || !Files.isDirectory(canonical)
                || Files.exists(canonical.resolve("gui-receipt.json"), LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("fresh same-run GUI owner required; existing GUI intent cannot replay");
        }
        if (Files.exists(ownerFile, LinkOption.NOFOLLOW_LINKS)) {
            JsonObject previous = RunFiles.read(ownerFile);
            Path previousScope = requireCompletedGui(work, previous, record.get("runId"));
            if (previousScope.equals(canonical)
                    || !session.session().id().equals(previous.get("sessionId").getAsString())
                    || !previous.equals(RunFiles.read(previousScope.resolve("gui-receipt.json")))) {
                throw new IOException("previous GUI scope has no independent completion receipt");
            }
        }

        guiPending = true;
        JsonObject value = new JsonObject();
        value.addProperty("schemaVersion", 1);
        value.addProperty("runId", id);
        value.addProperty("sessionId", session.session().id());
        value.addProperty("scope", work.relativize(canonical).toString());
        value.addProperty("state", "pending");
        RunFiles.write(ownerFile, value);
    }

    public synchronized void completeGui(Path proof) throws IOException {
        requireIdle();
        Path canonical = proof.toRealPath();
        if (!guiPending || !canonical.startsWith(work) || !Files.isRegularFile(proof, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("same-run GUI completion evidence required");
        }
        Path ownerFile = work.resolve("gui-owner.json");
        JsonObject value = RunFiles.read(ownerFile);
        if (!value.keySet().equals(Set.of("schemaVersion", "runId", "sessionId", "scope", "state"))
                || !"pending".equals(value.get("state").getAsString()) || !id.equals(value.get("runId").getAsString())
                || session == null || !session.session().id().equals(value.get("sessionId").getAsString())) {
            throw new IOException("GUI owner differs");
        }
        Path scope = work.resolve(value.get("scope").getAsString()).toRealPath();
        if (scope.equals(work) || !scope.startsWith(work) || !canonical.startsWith(scope)) {
            throw new IOException("GUI completion proof is outside its scope");
        }
        value.addProperty("state", "complete");
        value.addProperty("evidence", work.relativize(canonical).toString());
        RunFiles.write(scope.resolve("gui-receipt.json"), value);
        RunFiles.write(ownerFile, value);
        guiPending = false;
    }

    public synchronized Operation pending() { return active; }

    public synchronized boolean rejectedInstallBeforeAdmission() { return rejectedInstallBeforeAdmission; }

    private void requireInstallRejection(JsonObject operation, Path proof) throws IOException {
        ru.voboost.tests.installer.cli.InstallerInstallRejection.require(work,
                record.get("machine").getAsString(), operation.get("sessionId").getAsString(),
                operation.getAsJsonObject("input"), proof);
    }

    public synchronized boolean hasFailedInstallHistory() { return failedInstallHistory; }

    public synchronized boolean failedInstallNeedsCleanup() { return failedInstallCleanup; }

    public synchronized Path failedInstallEvidence() throws IOException {
        if (failedInstallEvidence == null) throw new IOException("failed install evidence missing");
        return failedInstallEvidence;
    }


    public Path evidence(String relative) throws IOException {
        if (relative == null || relative.isBlank()) throw new IOException("retained evidence path missing");
        Path value = Path.of(relative);
        Path file = work.resolve(value).normalize();
        if (value.isAbsolute() || !file.startsWith(work) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || !file.toRealPath().startsWith(work)) throw new IOException("retained evidence is outside this run");
        return file;
    }

    public synchronized OwnedSession start(VoyemuClient client, String profile, boolean fresh, boolean withCluster)
            throws IOException, InterruptedException {
        if (closed || retirementOnly || session != null || active != null) throw new IOException("run cannot start another session");
        if (stockQualification != null && (!fresh || !withCluster))
            throw new IOException("stock qualification requires a fresh session with QNX");
        Path sessionWork = RunFiles.directory(work.resolve("session"));
        startNotExecuted = false;
        try {
            OwnedSession owned = OwnedSession.start(client, profile, Path.of(record.get("machine").getAsString()),
                sessionWork, fresh, withCluster);
            attach(owned);
            return owned;
        } catch (IOException | InterruptedException | RuntimeException failure) {
            startNotExecuted = failure instanceof OwnedSession.NotStarted
                || !Files.exists(sessionWork.resolve("start/dispatch"), LinkOption.NOFOLLOW_LINKS);
            throw failure;
        }
    }

    public synchronized void attach(OwnedSession owned) throws IOException {
        if (closed || retirementOnly || session != null) throw new IOException("run cannot attach a session");
        if (stockQualification != null) stockQualification.requireNewSession(owned.session().id());
        if (active != null && (!active.recovered || !owned.session().id().equals(active.value.get("sessionId").getAsString())))
            throw new IOException("retained operation belongs to another session");
        if (owned.cleanupVerified()) requireStop();
        else owned.beforeStop(this::requireStop);
        session = owned;
        if (stockQualification != null) stockQualification.requireCurrentInstance(owned.machineManifestSha256());
        record.addProperty("state", active == null ? "ready" : "operation");
        persist();
    }

    /** Reconcile the retained start without issuing another start request. */
    public synchronized OwnedSession resumeSession(VoyemuClient client, String profile)
            throws IOException, InterruptedException {
        if (closed || retirementOnly || session != null) throw new IOException("run already has a session");
        try {
            OwnedSession owned = OwnedSession.resume(client, profile,
                Path.of(record.get("machine").getAsString()), work.resolve("session"));
            attach(owned);
            return owned;
        } catch (OwnedSession.NotStarted rejected) {
            startNotExecuted = true;
            throw rejected;
        }
    }

    /** Leave a ready owned session for the next Gradle stage. */
    public synchronized void handoff() throws IOException {
        requireAdmitted();
        requireStop();
        if (rejectedInstallBeforeAdmission || session == null || session.cleanupVerified()) throw new IOException("No live session to hand off");
        releaseLease();
    }

    /** Release this process's lock while retaining all durable ownership and evidence. */
    public synchronized void releaseLease() throws IOException {
        if (closed) return;
        closed = true;
        lease.close();
    }

    public synchronized void requireTestReady() throws IOException {
        requireAdmitted();
        requireStockObservationReady(session);
    }

    public synchronized void requireStockObservationReady(OwnedSession observed) throws IOException {
        requireStop();
        if (rejectedInstallBeforeAdmission) throw new IOException("rejected initial install requires owned session cleanup");
        if (session == null || session != observed || session.cleanupVerified()) throw new IOException("No live test session");
        session.requireActive();
    }

    public synchronized void admitStock(InstallerDriver.StockBaseline proof) throws IOException {
        if (stockQualification == null) throw new IOException("no stock qualification is pending");
        requireStockObservationReady(proof.session());
        if (!stockQualification.manifest().equals(proof.manifest()))
            throw new IOException("stock proof belongs to another candidate");
        if (!proof.evidence().isAbsolute() || !proof.evidence().startsWith(work))
            throw new IOException("stock evidence is outside this run");
        Path evidence = evidence(work.relativize(proof.evidence()).toString());
        stockQualification.requireCurrentInstance(session.machineManifestSha256());
        stockQualification.publish(record, session.session().id(), evidence);
        stockQualification = null;
    }

    private void requireAdmitted() throws IOException {
        if (stockQualification != null) throw new IOException("stock qualification must pass before product work");
    }

    /** Read-only journal identity for cross-layer evidence links. */
    public synchronized JsonObject identity() { return record.deepCopy(); }

    public synchronized boolean owns(OwnedSession owned) { return !closed && session == owned; }

    public synchronized Operation reserve(Kind kind, JsonObject input) throws IOException {
        requireAdmitted();
        return reserveOperation(kind, input);
    }

    public synchronized Operation reserveStockPolicyReboot(JsonObject input) throws IOException {
        if (input == null || !new JsonPrimitive("stock-policy-witness").equals(input.get("phase"))
                || stockQualification != null && (sequence != 0
                    || !new JsonPrimitive(stockQualification.manifest()).equals(input.get("manifest")))) {
            throw new IOException("one Android policy witness reboot is allowed during qualification");
        }
        return reserveOperation(Kind.REBOOT, input);
    }

    private Operation reserveOperation(Kind kind, JsonObject input) throws IOException {
        requireIdle();
        if (rejectedInstallBeforeAdmission) throw new IOException("rejected initial install requires owned session cleanup");
        if (failedInstallCleanup && (kind != Kind.UNINSTALL || input == null
                || !input.has("phase") || !input.get("phase").isJsonPrimitive()
                || !input.getAsJsonPrimitive("phase").isString()
                || !"failed-install-cleanup".equals(input.get("phase").getAsString()))) {
            throw new IOException("failed install requires normal uninstall before another mutation");
        }
        if (session == null || session.cleanupVerified()) throw new IOException("live verified session required before product mutation");
        session.requireActive();
        if (sequence >= 999999) throw new IOException("run operation count exceeds bound");
        if (kind == null || input == null || input.isEmpty()) throw new IOException("operation kind and input required");
        Path directory = RunFiles.directory(work.resolve("operations").resolve(String.format(java.util.Locale.ROOT, "%06d", ++sequence)));
        JsonObject value = new JsonObject(); value.addProperty("schemaVersion", 1); value.addProperty("runId", id);
        value.addProperty("sessionId", session.session().id()); value.addProperty("kind", kind.name());
        value.add("input", input.deepCopy()); value.addProperty("state", "reserved");
        Operation operation = new Operation(directory.resolve("operation.json"), value);
        active = operation;
        RunFiles.write(operation.path, value);
        record.addProperty("state", "operation"); persist();
        return operation;
    }

    private synchronized void requireIdle() throws IOException {
        if (closed || retirementOnly || active != null) throw new IOException("BLOCKED: product operation is nonterminal; session shutdown and further mutations are forbidden");
    }

    private synchronized void requireStop() throws IOException {
        requireIdle();
        if (failedInstallCleanup) throw new IOException("failed install cleanup is not verified");
        if (guiPending) throw new IOException("BLOCKED: native GUI outcome remains unknown; guest owner retained");
    }

    private void persist() throws IOException {
        if (stockQualification != null) stockQualification.requirePreviousOwner();
        RunFiles.write(work.resolve("run.json"), record);
        if (stockQualification == null) RunFiles.write(owner, record);
    }

    public final class Operation implements AutoCloseable {
        private final Path path;
        private final JsonObject value;
        private boolean dispatched, terminal, verificationRecorded, recovered;
        private Operation(Path path, JsonObject value) { this.path = path; this.value = value; }

        public Path receiptPath() { return path; }

        public Kind kind() { return Kind.valueOf(value.get("kind").getAsString()); }
        public JsonObject input() { return value.getAsJsonObject("input").deepCopy(); }

        public void observePriorBoot(String bootId) throws IOException {
            synchronized (ProductRun.this) {
                if (closed || retirementOnly || active != this || dispatched || recovered || bootId == null
                        || !bootId.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
                    throw new IOException("prior boot must be observed before dispatch");
                value.getAsJsonObject("input").addProperty("priorBoot", bootId);
                RunFiles.write(path, value);
            }
        }

        public void process(java.util.List<String> command, Path out, Path err) throws IOException {
            synchronized (ProductRun.this) {
                if (closed || retirementOnly || active != this || terminal || !dispatched || recovered || command.isEmpty()
                        || value.getAsJsonObject("input").has("process")) throw new IOException("operation process already bound or not dispatched");
                JsonObject process = new JsonObject(); JsonArray arguments = new JsonArray();
                command.forEach(arguments::add); process.add("command", arguments);
                for (Path file : java.util.List.of(out, err)) {
                    if (!file.toAbsolutePath().normalize().startsWith(work)) throw new IOException("process evidence outside run");
                }
                process.addProperty("stdout", work.relativize(out.toAbsolutePath().normalize()).toString());
                process.addProperty("stderr", work.relativize(err.toAbsolutePath().normalize()).toString());
                value.getAsJsonObject("input").add("process", process);
                RunFiles.write(path, value);
            }
        }

        public void dispatch() throws IOException {
            synchronized (ProductRun.this) {
                if (closed || retirementOnly || active != this || terminal || dispatched || recovered) throw new IOException("operation cannot dispatch again");
                // An uncertain durable write is never an authorization to send again.
                dispatched = true;
                value.addProperty("state", "dispatched"); RunFiles.write(path, value);
            }
        }

        /** Call only after independent verification; these are actual retained evidence paths. */
        public void complete(Path... evidence) throws IOException {
            finish("verified", evidence);
        }

        /** Resolves terminal mutation only; failed acceptance is never a verified install. */
        public void failInstall(Path proof) throws IOException {
            synchronized (ProductRun.this) {
                if (kind() != Kind.INSTALL && kind() != Kind.UPDATE) {
                    throw new IOException("only an install may be reconciled as failed");
                }
                ru.voboost.tests.installer.cli.FailedInstallReconciliation.require(
                        RunFiles.read(proof), input());
                finish("failed-reconciled", proof);
            }
        }

        public void rejectUninstall(Path proof) throws IOException {
            synchronized (ProductRun.this) {
                if (kind() != Kind.UNINSTALL) throw new IOException("only uninstall may be rejected");
                ru.voboost.tests.installer.cli.InstallerRemovalRejection.require(RunFiles.read(proof), input());
                finish("rejected", proof);
            }
        }

        public void rejectInstallBeforeAdmission(Path proof) throws IOException {
            synchronized (ProductRun.this) {
                if (kind() != Kind.INSTALL || sequence != 1 || !recovered
                        || !"unknown".equals(value.get("state").getAsString())) {
                    throw new IOException("initial unknown install required for pre-admission rejection");
                }
                requireInstallRejection(value, proof);
                finish("rejected", proof);
                rejectedInstallBeforeAdmission = true;
            }
        }

        private void finish(String state, Path... evidence) throws IOException {
            synchronized (ProductRun.this) {
                if (closed || retirementOnly || active != this || terminal || !dispatched || evidence.length == 0)
                    throw new IOException("dispatched operation and terminal evidence required");
                JsonArray files = new JsonArray();
                for (Path file : evidence) {
                    Path canonical = file.toRealPath();
                    if (!canonical.startsWith(work) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("terminal evidence must belong to this run");
                    files.add(work.relativize(canonical).toString());
                }
                if (failedInstallCleanup && kind() == Kind.UNINSTALL && state.equals("verified")) {
                    ru.voboost.tests.installer.cli.FailedInstallReconciliation.requireNormalCleanup(
                            evidence[0], input());
                }
                value.add("evidence", files); value.addProperty("state", state);
                RunFiles.write(path, value);
                verificationRecorded = true;
                if (state.equals("failed-reconciled")) {
                    failedInstallEvidence = evidence[0].toRealPath();
                    failedInstallHistory = true;
                    failedInstallCleanup = true;
                } else if (kind() == Kind.UNINSTALL && state.equals("verified")) {
                    failedInstallCleanup = false;
                }
                record.addProperty("state", "ready"); persist();
                terminal = true; active = null;
            }
        }

        public void inputNotStarted(OwnedSession.NotStarted rejection) throws IOException {
            synchronized (ProductRun.this) {
                if (!rejection.inputCoverageUnavailable() || kind() != Kind.CONFIGURE
                        || closed || active != this || terminal || !dispatched || recovered) throw rejection;
                value.addProperty("state", "not-dispatched");
                RunFiles.write(path, value);
                record.addProperty("state", "ready");
                persist();
                active = null;
                terminal = true;
            }
        }

        @Override public void close() throws IOException {
            synchronized (ProductRun.this) {
                if (retirementOnly || terminal || verificationRecorded || active != this) return;
                value.addProperty("state", dispatched ? "unknown" : "not-dispatched");
                RunFiles.write(path, value);
                if (!dispatched) {
                    record.addProperty("state", "ready"); persist(); active = null; terminal = true;
                }
            }
        }
    }

    @Override public synchronized void close() throws IOException, InterruptedException {
        if (closed) return;
        Throwable failure = null;
        try {
            requireStop();
            if (guiPending) throw new IOException("BLOCKED: native GUI outcome remains unknown; guest owner retained");
            if (session == null && !startNotExecuted)
                throw new IOException("BLOCKED: session start outcome is not reconciled; machine owner retained");
            if (session != null) session.close();
            record.addProperty("state", "complete"); persist();
        } catch (IOException | InterruptedException | RuntimeException error) {
            failure = error;
            throw error;
        } finally {
            closed = true;
            try { lease.close(); }
            catch (IOException cleanup) { if (failure != null) failure.addSuppressed(cleanup); else throw cleanup; }
        }
    }
}
