package ru.voboost.voyemu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.EmulatorCheckReport;
import ru.voboost.voyemu.EmulatorPreparation.Candidate;
import ru.voboost.voyemu.EmulatorPreparation.Lane;

/** Owns the lifecycle around the selected JUnit cases. */
public final class EmulatorRun {
    private static final String STOCK_OEM_WINDOWS = "stock-oem-windows";
    private static final String STOCK_MACHINE_BASELINE = "stock-machine-baseline";
    private static final Map<String, List<String>> SUITES = Map.ofEntries(
            Map.entry("generic", List.of("ru.voboost.tests.installer.cli.SessionLifecycleTest")),
            Map.entry(STOCK_OEM_WINDOWS, List.of("ru.voboost.voyemu.StockOemWindowsTest")),
            Map.entry(STOCK_MACHINE_BASELINE, List.of("ru.voboost.voyemu.StockMachineBaselineTest")),
            Map.entry("installer-cli", List.of("ru.voboost.tests.installer.cli.InstallerCliLifecycleTest")),
            Map.entry("installer-gui", List.of("ru.voboost.tests.installer.gui.InstallerGuiLifecycleTest")),
            Map.entry("agent-pedestrian-warning", List.of("ru.voboost.tests.agents.AgentPedestrianWarning")),
            Map.entry("agent-vehicle-outing", List.of("ru.voboost.tests.agents.AgentVehicleOuting")),
            Map.entry("agent-forced-ev", List.of("ru.voboost.tests.agents.AgentForcedEv")),
            Map.entry("agent-settings", List.of("ru.voboost.tests.agents.AgentSettingsSections")),
            Map.entry("agent-settings-engineering-menu", List.of("ru.voboost.tests.agents.AgentSettingsEngineeringMenu")),
            Map.entry("agent-keyboard", List.of("ru.voboost.tests.agents.AgentKeyboard")),
            Map.entry("agent-launcher", List.of("ru.voboost.tests.agents.AgentLauncher")),
            Map.entry("agent-i18n-ru", List.of("ru.voboost.tests.agents.AgentI18nRussian")),
            Map.entry("agent-vehicle-display-auto-lift", List.of("ru.voboost.tests.agents.AgentVehicleDisplayAutoLift")),
            Map.entry("agent-phone", List.of("ru.voboost.tests.agents.AgentPhone")),
            Map.entry("agent-media-apps", List.of("ru.voboost.tests.agents.AgentMediaApps")),
            Map.entry("agent-media-popup-external-apps", List.of("ru.voboost.tests.agents.AgentMediaPopupExternalApps")),
            Map.entry("agent-steering-media-app-switcher", List.of("ru.voboost.tests.agents.AgentSteeringMediaAppSwitcher")),
            Map.entry("agent-steering-media-session", List.of("ru.voboost.tests.agents.AgentSteeringMediaSession")),
            Map.entry("agent-i18n-en", List.of("ru.voboost.tests.agents.AgentI18nEnglish")),
            Map.entry("agent-font-cyrillic", List.of("ru.voboost.tests.agents.AgentFontCyrillic")),
            Map.entry("agent-vehicle-restore-drive", List.of("ru.voboost.tests.agents.AgentVehicleRestoreDrive")),
            Map.entry("agent-vehicle-restore-seats", List.of("ru.voboost.tests.agents.AgentVehicleRestoreSeats")),
            Map.entry("agent-cluster-theme-minimalist", List.of("ru.voboost.tests.agents.AgentClusterThemeMinimalist")),
            Map.entry("agent-ui-qinggan", List.of("ru.voboost.tests.agents.AgentUiQinggan")));
    private static final List<String> ORDER = List.of("generic", "installer-cli",
            "agent-pedestrian-warning", "agent-vehicle-outing", "agent-forced-ev",
            "agent-settings-engineering-menu", "agent-keyboard", "agent-launcher", "agent-i18n-ru",
            "agent-vehicle-display-auto-lift", "agent-phone", "agent-media-apps", "agent-media-popup-external-apps",
            "agent-steering-media-app-switcher", "agent-steering-media-session", "agent-i18n-en", "agent-font-cyrillic",
            "agent-vehicle-restore-drive", "agent-vehicle-restore-seats", "agent-cluster-theme-minimalist", "agent-ui-qinggan",
            "agent-settings");
    private static final String UPDATE = "updatesFromPreviousRelease";
    private static final String REINSTALL = "reinstallsOverPreviousResourceRelease";

    private record Case(String suite, Class<?> type, java.lang.reflect.Method method) {
        String name() { return type.getName() + "." + method.getName(); }
        String role() { return suite.startsWith("agent-") ? "agents" : "installer"; }
        CoversAgent coverage() {
            var coverage = method.getAnnotation(CoversAgent.class);
            return coverage == null ? type.getAnnotation(CoversAgent.class) : coverage;
        }

        List<String> agents() {
            var coverage = coverage();
            return coverage == null ? List.of() : List.of(coverage.value());
        }

        EmulatorCheckReport.Case reportCase() {
            var coverage = coverage();
            return new EmulatorCheckReport.Case(name(), role(), agents(), coverage != null && coverage.partial());
        }
    }

    record Plan(List<Case> cases, boolean requireAll) {
        private Plan(List<Case> cases) { this(cases, false); }

        Plan forCandidate(Candidate candidate) throws IOException {
            return candidate == null ? this : forCandidate(EmulatorPreparation.packagedAgents(candidate));
        }

        Plan forCandidate(List<String> packagedAgents) throws IOException {
            Set<String> packaged = Set.copyOf(packagedAgents);
            List<Case> applicable = new ArrayList<>();
            List<String> unavailable = new ArrayList<>();
            for (Case test : cases) {
                var missing = test.agents().stream().filter(agent -> !packaged.contains(agent)).sorted().toList();
                if (missing.isEmpty()) applicable.add(test);
                else unavailable.add(test.name() + " " + missing);
            }
            if (applicable.isEmpty() || (requireAll && !unavailable.isEmpty())) {
                throw new IOException("Selected emulator cases require agents absent from the candidate: "
                        + String.join(", ", unavailable));
            }
            return new Plan(List.copyOf(applicable), requireAll);
        }

        List<String> caseNames() {
            return cases.stream().map(Case::name).toList();
        }

        List<EmulatorCheckReport.Case> reportCases() {
            return cases.stream().map(Case::reportCase).toList();
        }

        List<Case> forRole(String role) {
            return cases.stream().filter(test -> role.equals(test.role())).toList();
        }

        boolean needsCandidate() {
            return cases.stream().anyMatch(test -> !"generic".equals(test.suite()));
        }

        boolean stockOemWindows() {
            return cases.stream().anyMatch(test -> STOCK_OEM_WINDOWS.equals(test.suite()));
        }

        boolean stockObservation() {
            return cases.stream().anyMatch(test -> Set.of(STOCK_OEM_WINDOWS, STOCK_MACHINE_BASELINE).contains(test.suite()));
        }

        boolean includesUpdate() {
            return cases.stream().anyMatch(test -> Set.of(UPDATE, "updatesFromPreviousReleaseWithChangedAgentSelection", "updatesAcrossDisconnectedInstaller", "updatesAcrossAdbTransportLoss").contains(test.method().getName()));
        }

        boolean includesReinstall() {
            return cases.stream().anyMatch(test -> REINSTALL.equals(test.method().getName()));
        }

        boolean usesPrevious() { return includesUpdate() || includesReinstall(); }
    }

    private record Packages(Candidate current, Candidate previous) implements AutoCloseable {
        @Override public void close() throws Exception {
            try (current; previous) {
                // Each Candidate detaches its own read-only mount.
            }
        }
    }

    private EmulatorRun() {}

    public static void main(String[] args) throws Exception {
        if ("migrate-owner".equals(args[0])) {
            if (Boolean.getBoolean("emulatorDryRun") || System.getProperty("emulatorTests") != null
                    || System.getProperty("emulatorSuite") != null)
                throw new IOException("emulatorMigrateOwner does not accept test selection options");
            String retainedRun = System.getProperty("resumeRun");
            String machine = System.getProperty("machine");
            if (retainedRun == null || machine == null)
                throw new IOException("explicit machine and retained resumeRun are required");
            Path owner = ProductRun.migrateOwner(MachineLease.configuredRoot(),
                    Path.of(System.getProperty("testWorkDir")), Path.of(machine), Path.of(retainedRun));
            System.out.println("Emulator ownership: " + owner);
            return;
        }
        String suite = System.getProperty("emulatorSuite", "all");
        String filter = System.getProperty("emulatorTests");
        Plan plan = select(suite, filter);
        boolean full = "all".equals(suite) && filter == null;
        if (Boolean.getBoolean("emulatorDryRun")) {
            plan.cases().forEach(test -> System.out.println(test.name()));
            return;
        }
        if ("reinstall-installed".equals(System.getProperty("prepareExisting"))
                && !("check".equals(args[0]) && System.getProperty("checkRun") == null && plan.cases().size() == 1
                    && plan.cases().get(0).name().equals("ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.reinstallsSignedProductAfterBoundedInjectionFailure"))) {
            throw new IOException("reinstall-installed requires a new check of exactly the degraded reinstall case");
        }
        if (plan.stockObservation() && (!"check".equals(args[0]) || System.getProperty("checkRun") != null
                || !"require-absent".equals(System.getProperty("prepareExisting", "require-absent"))))
            throw new IOException("stock observation requires a new emulatorCheck with an already absent Android product");
        Path base = Path.of(System.getProperty("testWorkDir")).toAbsolutePath();
        Files.createDirectories(base);
        Path root = RunFiles.directory(base.resolve("lifecycle"));
        Path locks = MachineLease.configuredRoot();
        if ("check".equals(args[0])) {
            check(root, locks, plan, full);
            return;
        }
        String role = plan.cases().get(0).role();
        if (plan.forRole(role).size() != plan.cases().size()) {
            throw new IOException("Select one role with -Psuite for standalone emulator stages");
        }
        Path job = RunFiles.directory(root.resolve("manual"));
        Plan preparation = plan.includesReinstall() ? plan
                : new Plan(select(System.getProperty("emulatorSuite"), null).forRole(role));
        Lane lane = lane(role, preparation);
        String retainedCheck = System.getProperty("checkRun");
        if (retainedCheck != null) {
            if (!Set.of("reconcile", "test", "stop").contains(args[0]) || !retainedCheck.matches("check-[0-9]+"))
                throw new IOException("checkRun requires emulatorReconcile, emulatorTest or emulatorStop");
            Path retained = root.resolve(retainedCheck);
            if (!Files.isDirectory(retained, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Retained check directory is missing");
            try (var lease = MachineLease.acquire(root.resolve("manual-locks"), retained)) {
                continueCheck(retained, locks, plan, lane, args[0]);
            }
            return;
        }
        Path work = RunFiles.directory(job.resolve(role));
        try (var lease = MachineLease.acquire(root.resolve("manual-locks"), job)) {
            switch (args[0]) {
                case "prepare" -> prepareStandalone(job, work, locks, preparation, plan, lane);
                case "start" -> startStandalone(job, work, locks, preparation, lane);
                case "test" -> testStandalone(job, work, locks, preparation, plan, lane);
                case "reconcile" -> reconcileStandalone(job, work, locks, preparation, lane);
                case "stop" -> stopStandalone(job, work, locks, preparation, lane);
                default -> throw new IOException("Unknown emulator stage " + args[0]);
            }
        }
    }

    /** Stops before selecting scenarios when a machine is held by a stale owner or operation. */
    private static void requireMachinesReady(Path locks, Plan plan) throws Exception {
        for (String role : List.of("installer", "agents")) {
            if (plan.forRole(role).isEmpty()) continue;
            Lane selected;
            try {
                selected = lane(role, plan);
            } catch (RuntimeException | IOException unresolved) {
                // A missing or invalid machine configuration is reported on its normal path below.
                continue;
            }
            if (!selected.cluster()) continue;
            MachineReadiness.requireQuiescent(locks, selected.configuration().machine(), selected.machineName());
        }
    }

    private static void check(Path root, Path locks, Plan discovered, boolean full) throws Exception {
        requireMachinesReady(locks, discovered);
        Path job = Files.createTempDirectory(root, "check-");
        System.out.println("Emulator evidence: " + job);
        var outcomes = new java.util.concurrent.ConcurrentHashMap<String, EmulatorCheckReport.Outcome>();
        var selected = discovered.reportCases();
        List<String> packagedAgents = List.of();
        var required = EmulatorCoverage.required(packagedAgents);
        var identity = new JsonObject();
        if (discovered.stockObservation()) identity.addProperty("stockObservation", true);
        String runId = System.getProperty("checkRunId");
        if (runId != null) identity.addProperty("runId", runId);
        Exception failure = null;
        try (Packages packages = openPackages(job, discovered)) {
            if (packages.current() != null) {
                Candidate candidate = packages.current();
                identity.addProperty("candidate", candidate.file().toString());
                identity.addProperty("manifest", candidate.manifest());
                identity.addProperty("catalog", candidate.catalog());
                packagedAgents = EmulatorPreparation.packagedAgents(candidate);
            }
            if (packages.previous() != null) {
                identity.addProperty("previous", packages.previous().file().toString());
                identity.addProperty("previousManifest", packages.previous().manifest());
                identity.addProperty("previousCatalog", packages.previous().catalog());
            }
            required = EmulatorCoverage.required(packagedAgents);
            Plan plan = packages.current() == null ? discovered : discovered.forCandidate(packagedAgents);
            selected = plan.reportCases();
            if (full) EmulatorCoverage.validateKnownCases(discovered.caseNames(), required);
            List<Lane> lanes = new ArrayList<>();
            for (String role : List.of("installer", "agents")) {
                var tests = plan.forRole(role);
                if (!tests.isEmpty()) lanes.add(lane(role, new Plan(tests)));
            }
            var actions = new ArrayList<Callable<Void>>();
            for (var scheduled : EmulatorPreparation.schedule(lanes)) {
                Lane lane = scheduled.lane();
                Path work = RunFiles.directory(job.resolve(lane.role()));
                var lanePlan = new Plan(plan.forRole(lane.role()));
                actions.add(() -> {
                    cycle(work, locks, lanePlan, scheduled, packages, outcomes);
                    return null;
                });
            }
            boolean parallel = lanes.size() == 2
                    && !lanes.get(0).configuration().machine().equals(lanes.get(1).configuration().machine());
            System.out.println("Emulator lanes: " + (parallel ? "parallel" : "sequential"));
            runLanes(actions, parallel);
        } catch (Exception error) {
            failure = error;
        }
        var report = EmulatorCheckReport.summarize(selected, outcomes, packagedAgents,
                required, full, failure == null ? null : failure.toString());
        identity.entrySet().forEach(entry -> report.add(entry.getKey(), entry.getValue()));
        JsonObject laneReports = new JsonObject();
        for (String role : List.of("installer", "agents")) {
            Path laneResult = job.resolve(role).resolve("result.json");
            if (Files.isRegularFile(laneResult)) {
                var lane = RunFiles.read(laneResult);
                lane.addProperty("report", laneResult.toString());
                laneReports.add(role, lane);
            }
        }
        report.add("lanes", laneReports);
        Path reportPath = job.resolve("report.json");
        RunFiles.write(reportPath, report);
        System.out.println("Emulator report: " + reportPath);
        if (failure != null) throw failure;
        if (!"passed".equals(report.get("status").getAsString()))
            throw new IOException("Emulator coverage is incomplete. See " + reportPath);
    }

    private static void runLanes(List<Callable<Void>> actions, boolean parallel) throws Exception {
        if (!parallel) {
            Exception failure = null;
            for (var action : actions) {
                try { action.call(); }
                catch (Exception error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
            if (failure != null) throw failure;
            return;
        }
        var executor = Executors.newFixedThreadPool(actions.size());
        try {
            var results = executor.invokeAll(actions);
            Exception failure = null;
            for (var result : results) {
                try { result.get(); }
                catch (java.util.concurrent.ExecutionException error) {
                    if (failure == null) failure = new IOException("Parallel emulator lane failed", error.getCause());
                    else failure.addSuppressed(error.getCause());
                }
            }
            if (failure != null) throw failure;
        } finally {
            executor.shutdownNow();
            if (!executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)) {
                throw new IOException("Emulator lanes did not terminate");
            }
        }
    }

    private static void cycle(Path work, Path locks, Plan plan, EmulatorPreparation.ScheduledLane scheduled,
            Packages packages, Map<String, EmulatorCheckReport.Outcome> outcomes) throws Exception {
        Lane lane = scheduled.lane();
        boolean restoreStock = scheduled.stock() == EmulatorPreparation.StockPolicy.RESTORE_AFTER;
        Candidate candidate = plan.needsCandidate() ? packages.current() : null;
        Path receipt = work.resolve("result.json");
        JsonObject result = lane.identity();
        var crashes = new AndroidCrashObservation();
        String stage = "start";
        long started = System.nanoTime();
        try {
            try (var session = openCheckSession(lane, work, locks, candidate, crashes, result, plan.stockObservation())) {
                result.addProperty("session", session.session.session().id());
                Path qualification = session.work.resolve("stock-qualification.json");
                if (Files.isRegularFile(qualification)) result.addProperty("stockQualification", qualification.toString());
                stage = "prepare";
                String preparation = scheduled.stock() == EmulatorPreparation.StockPolicy.REQUIRE_ABSENT
                        ? "require-absent" : System.getProperty("prepareExisting", "require-absent");
                if (restoreStock) session.installer.prepare(preparation, crashes);
                AutoCloseable cleanup = () -> {
                    if (!restoreStock) return;
                    try (AutoCloseable sample = () -> session.session.observeCrashes(
                            crashes, AndroidCrashObservation.Boundary.CHECKPOINT)) {
                        session.restoreStock();
                        result.addProperty("stockRestored", true);
                    } catch (Exception error) {
                        result.addProperty("stockRestoreDiagnostic", error.toString());
                        throw error;
                    }
                };
                try (cleanup) {
                    if (!plan.stockObservation() && !"reinstall-installed".equals(preparation))
                        session.preparePackage(preparation, crashes);
                    session.requireAgentReadiness();
                    stage = "test";
                    executeMonitored(plan, session, packages.previous(), outcomes, crashes);
                    if (restoreStock) stage = "restore-stock";
                }
                stage = "stop";
            }
            if (crashes.hasNewCrashes()) {
                stage = "android-crash-observation";
                throw new IOException("Voyemu reported new Android fatalities or ANRs; see the lane report");
            }
            result.addProperty("status", "passed");
        } catch (Exception | Error failure) {
            result.addProperty("status", "failed");
            result.addProperty("stage", stage);
            result.addProperty("diagnostic", failure.toString());
            throw failure;
        } finally {
            result.add("androidCrashes", crashes.report());
            result.addProperty("elapsedMillis", (System.nanoTime() - started) / 1_000_000);
            RunFiles.write(receipt, result);
        }
    }

    private static EmulatorPreparation openCheckSession(Lane lane, Path work, Path locks, Candidate candidate,
            AndroidCrashObservation crashes, JsonObject result, boolean stockObservation) throws Exception {
        Path first = sessionWork(work);
        result.addProperty("sessionWork", first.toString());
        String root = stockObservation ? null : System.getProperty("productPublicRoot");
        Path stockPublicRoot = root == null ? null : Path.of(root);
        try {
            return EmulatorPreparation.open(lane, first, locks, candidate, crashes, stockPublicRoot);
        } catch (OwnedSession.SdkBootstrapFailure failure) {
            // open() has closed and verified the first session if there is no cleanup failure.
            if (failure.getSuppressed().length != 0) throw failure;
            result.addProperty("failedStartup", first.toString());
            System.out.println("Voyemu SDK bootstrap failed; opening a new session after verified stop. Evidence: " + first);
            try {
                Path next = sessionWork(work);
                result.addProperty("sessionWork", next.toString());
                return EmulatorPreparation.open(lane, next, locks, candidate, crashes, stockPublicRoot);
            } catch (Exception retry) {
                retry.addSuppressed(failure);
                throw retry;
            }
        }
    }

    private static void prepareStandalone(Path job, Path work, Path locks, Plan preparation, Plan requested,
            Lane lane) throws Exception {
        Path receipt = work.resolve("prepared.json");
        if (Files.exists(receipt)) throw new IOException("Preparation already exists at " + receipt);
        Packages packages = openPackages(job, preparation);
        try {
            requested.forCandidate(packages.current());
            prepare(work, locks, lane, packages.current());
            var state = lane.identity();
            if (packages.current() != null) state.add("candidate", packages.current().receipt());
            if (packages.previous() != null) state.add("previous", packages.previous().receipt());
            RunFiles.write(receipt, state);
            System.out.println("Prepared emulator: " + receipt);
        } catch (Exception | Error failure) {
            try { packages.close(); }
            catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static void startStandalone(Path job, Path work, Path locks, Plan plan, Lane lane) throws Exception {
        Path receipt = work.resolve("session.json");
        if (Files.exists(receipt)) throw new IOException("Test session already exists at " + receipt);
        var packages = claimPackages(job, work, plan, lane);
        var session = EmulatorPreparation.start(lane, sessionWork(work), locks, packages.current());
        try {
            RunFiles.write(receipt, session.receipt());
            session.run.handoff();
            System.out.println("Started emulator session: " + receipt);
        } catch (Exception | Error failure) {
            try { session.close(); }
            catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static void testStandalone(Path job, Path work, Path locks, Plan preparation, Plan plan, Lane lane)
            throws Exception {
        var packages = claimPackages(job, work, preparation, lane);
        var selected = plan.forCandidate(packages.current());
        var session = claimSession(work, locks, lane, packages, false);
        try { executeInExistingSession(selected, session, packages.previous()); }
        finally { session.run.releaseLease(); }
    }

    private static void stopStandalone(Path job, Path work, Path locks, Plan plan, Lane lane) throws Exception {
        Path receipt = work.resolve("session.json");
        if (!Files.isRegularFile(receipt)) throw new IOException("No started session. Run emulatorStart first.");
        JsonObject session = RunFiles.read(receipt);
        if (!EmulatorPreparation.stopped(lane, work, session)) {
            var packages = claimPackages(job, work, plan, lane);
            EmulatorPreparation.claimForStop(lane, work, locks, packages.current(), session).close();
        }
        claimPackages(job, work, plan, lane, true).close();
        Files.delete(work.resolve("session.json"));
        Files.delete(work.resolve("prepared.json"));
    }

    private static String text(JsonObject object, String name) {
        var value = object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    private static void continueCheck(Path job, Path locks, Plan plan, Lane lane, String action) throws Exception {
        Path work = job.resolve(lane.role());
        if (!Files.isDirectory(work, java.nio.file.LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Retained emulator lane directory is missing");
        JsonObject report = RunFiles.read(job.resolve("report.json"));
        requireReusableCheck(report);
        JsonObject result = RunFiles.read(work.resolve("result.json"));
        for (var entry : lane.identity().entrySet()) {
            if (!entry.getValue().equals(result.get(entry.getKey()))) {
                throw new IOException("Retained emulator lane differs: " + entry.getKey());
            }
        }
        boolean reconcile = "reconcile".equals(action);
        if (reconcile && "installer".equals(lane.role()) && lane.cluster() && "failed".equals(text(result, "status"))
                && "prepare".equals(text(result, "stage"))) {
            reconcileFailedPreparation(job, work, locks, lane);
            return;
        }
        if (!"failed".equals(text(result, "status")) || !"test".equals(text(result, "stage")))
            throw new IOException("Retained check did not fail during tests");
        String expectedSession = text(result, "session");
        if (expectedSession == null || !expectedSession.matches("[0-9a-f]{32}"))
            throw new IOException("Invalid retained session identity");
        var matches = new java.util.ArrayList<Path>();
        try (var entries = Files.list(work)) {
            for (Path directory : entries.toList()) {
                if (!directory.getFileName().toString().matches("session-[0-9]+")
                        || !Files.isDirectory(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                Path ownership = directory.resolve("session/owned-session.json");
                if (Files.isRegularFile(ownership, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        && expectedSession.equals(text(RunFiles.read(ownership), "id"))) matches.add(directory);
            }
        }
        if (matches.size() != 1) throw new IOException("Retained check session is missing or ambiguous");
        JsonObject receipt = new JsonObject();
        receipt.addProperty("work", matches.get(0).getFileName().toString());
        receipt.addProperty("session", expectedSession);
        if ("stop".equals(action)) {
            if (!EmulatorPreparation.stopped(lane, work, receipt)) {
                EmulatorPreparation.claimForStop(lane, work, locks, null, receipt).close();
            }
            System.out.println("Stopped retained emulator session: " + matches.get(0));
            return;
        }
        Path mount = Files.createTempDirectory(job, reconcile ? "reconcile-" : "retest-");
        try (var packages = openPackages(mount, plan, !reconcile)) {
            requireRetainedPackages(report, packages.current(), packages.previous(), !reconcile && plan.usesPrevious());
            var selected = reconcile ? plan : plan.forCandidate(packages.current());
            boolean tryStockRejection = reconcile && lane.cluster() && "installer".equals(lane.role());
            var session = tryStockRejection
                    ? EmulatorPreparation.claimForInstallReconciliation(lane, work, locks, packages.current(), receipt)
                    : EmulatorPreparation.claim(lane, work, locks, packages.current(), receipt, reconcile);
            try {
                if (tryStockRejection && (session.run.rejectedInstallBeforeAdmission()
                        || (!session.session.cleanupVerified()
                            && session.installer.reconcileStockInstallRejection(packages.current().file(),
                                    report)))) {
                    session.run.close();
                    System.out.println("Stopped retained test session after a verified rejection before Android install: " + work);
                    return;
                }
                if (reconcile) {
                    if (session.session.cleanupVerified()) throw new IOException("Retained check session has already stopped");
                    session.installer.reconcilePending();
                    if (session.run.failedInstallNeedsCleanup()) {
                        session.installer.uninstall("failed-install-cleanup");
                        session.close();
                    }
                }
                else {
                    if (lane.agents()) session.installer.requireAgentCandidate();
                    executeInExistingSession(selected, session, packages.previous());
                }
            }
            finally { session.run.releaseLease(); }
        }
        System.out.println((reconcile ? "Reconciled emulator operation: " : "Retested emulator session: ") + work);
    }

    static void requireReusableCheck(JsonObject report) throws IOException {
        if (report.has("stockObservation"))
            throw new IOException("a retained stock observation cannot be repurposed as an installer run");
    }

    static void requireRetainedPackages(JsonObject report, Candidate current, Candidate previous,
            boolean usesPrevious) throws IOException {
        requireRetainedPackage(report, current, "candidate", "manifest", "catalog");
        if (usesPrevious || previous != null) {
            if (report.has("previous") && (text(report, "previousManifest") == null
                    || text(report, "previousCatalog") == null)) {
                throw new IOException("Retained emulator check has no verified previous DMG identity");
            }
            requireRetainedPackage(report, previous, "previous", "previousManifest", "previousCatalog");
        }
    }

    private static void requireRetainedPackage(JsonObject report, Candidate selected, String file,
            String manifest, String catalog) throws IOException {
        boolean same = selected == null ? !report.has(file)
                : selected.file().toString().equals(text(report, file))
                    && selected.manifest().equals(text(report, manifest))
                    && selected.catalog().equals(text(report, catalog));
        if (!same) throw new IOException("Retained emulator check requires the original verified " + file + " DMG");
    }

    private static void reconcileFailedPreparation(Path job, Path work, Path locks, Lane lane) throws Exception {
        List<Path> preparations;
        try (var entries = Files.list(work)) {
            preparations = entries.filter(path -> path.getFileName().toString().matches("(?:prepare|session)-[0-9]+"))
                    .filter(path -> Files.isDirectory(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)).toList();
        }
        if (preparations.size() != 1) throw new IOException("Retained preparation directory is missing or ambiguous");
        JsonObject report = RunFiles.read(job.resolve("report.json"));
        Path selected = candidatePath("candidateDmg");
        if (!"failed".equals(text(report, "status")) || !selected.toString().equals(text(report, "candidate")))
            throw new IOException("Retained preparation requires the original selected DMG from the failed check");
        Path retainedBinary = job.resolve("candidate/volume/Voboost Installer.app/Contents/MacOS/voboost-installer");
        Path mount = Files.createTempDirectory(job, "reconcile-preparation-");
        try (var candidate = Candidate.open(mount, selected)) {
            if (!candidate.manifest().equals(text(report, "manifest")) || !candidate.catalog().equals(text(report, "catalog")))
                throw new IOException("Retained preparation candidate identity differs from the failed check");
            EmulatorPreparation.reconcileAbsentPreparation(lane, preparations.get(0), locks, candidate, retainedBinary);
        }
        System.out.println("Reconciled and stopped failed emulator preparation: " + preparations.get(0));
    }

    private static void reconcileStandalone(Path job, Path work, Path locks, Plan plan, Lane lane) throws Exception {
        var packages = claimPackages(job, work, plan, lane);
        var session = claimSession(work, locks, lane, packages, true);
        try { session.installer.reconcilePending(); }
        finally { session.run.releaseLease(); }
        System.out.println("Reconciled emulator operation: " + work);
    }

    private static EmulatorPreparation claimSession(Path work, Path locks, Lane lane, Packages packages,
            boolean reconcile)
            throws Exception {
        Path receipt = work.resolve("session.json");
        if (!Files.isRegularFile(receipt)) throw new IOException("No started session. Run emulatorStart first.");
        return EmulatorPreparation.claim(lane, work, locks, packages.current(), RunFiles.read(receipt), reconcile);
    }

    private static void prepare(Path work, Path locks, Lane lane, Candidate candidate) throws Exception {
        Path preparation = Files.createTempDirectory(work, "prepare-");
        EmulatorPreparation.prepare(lane, preparation, locks, candidate,
                System.getProperty("prepareExisting", "require-absent"));
    }

    private static Path sessionWork(Path work) throws IOException {
        return Files.createTempDirectory(work, "session-");
    }

    private static Packages openPackages(Path job, Plan plan) throws Exception {
        return openPackages(job, plan, true);
    }

    private static Packages openPackages(Path job, Plan plan, boolean includePrevious) throws Exception {
        if (!plan.needsCandidate()) return new Packages(null, null);
        Path current = candidatePath("candidateDmg");
        Path previous = includePrevious && previousPackageRequested(plan) ? candidatePath("previousDmg") : null;
        if (current.equals(previous)) throw new IOException("Previous and current DMG must differ");
        Candidate candidate = Candidate.open(RunFiles.directory(job.resolve("candidate")), current);
        Candidate prior = null;
        try {
            if (previous != null) prior = Candidate.open(RunFiles.directory(job.resolve("previous")), previous);
            if (prior != null && Files.mismatch(prior.app().resolve("Contents/Resources/voboost.json"),
                    candidate.app().resolve("Contents/Resources/voboost.json")) == -1) {
                throw new IOException("Previous and current package contents must differ");
            }
            return new Packages(candidate, prior);
        } catch (Exception | Error failure) {
            try { new Packages(candidate, prior).close(); }
            catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private static Packages claimPackages(Path job, Path work, Plan plan, Lane lane) throws Exception {
        return claimPackages(job, work, plan, lane, false);
    }

    private static Packages claimPackages(Path job, Path work, Plan plan, Lane lane, boolean cleanup) throws Exception {
        Path receipt = work.resolve("prepared.json");
        if (!Files.isRegularFile(receipt)) throw new IOException("No prepared machine. Run emulatorPrepare first.");
        var state = RunFiles.read(receipt);
        for (var entry : lane.identity().entrySet()) {
            if (!entry.getValue().equals(state.get(entry.getKey()))) {
                throw new IOException("Prepared emulator differs: " + entry.getKey());
            }
        }
        if (previousPackageRequested(plan) && !state.has("previous")) {
            throw new IOException("Run emulatorPrepare with the same tests and previous DMG");
        }
        Candidate candidate = plan.needsCandidate() ? (cleanup
                ? Candidate.claimForCleanup(job.resolve("candidate"), candidatePath("candidateDmg"), state.getAsJsonObject("candidate"))
                : Candidate.claim(job.resolve("candidate"), candidatePath("candidateDmg"), state.getAsJsonObject("candidate"))) : null;
        Candidate previous = state.has("previous") ? (cleanup
                ? Candidate.claimForCleanup(job.resolve("previous"), candidatePath("previousDmg"), state.getAsJsonObject("previous"))
                : Candidate.claim(job.resolve("previous"), candidatePath("previousDmg"), state.getAsJsonObject("previous"))) : null;
        return new Packages(candidate, previous);
    }

    private static boolean previousPackageRequested(Plan plan) {
        return plan.usesPrevious() && System.getProperty("previousDmg") != null;
    }

    private static Path candidatePath(String key) throws IOException {
        String value = System.getProperty(key);
        if (value == null || !Path.of(value).isAbsolute() || !Files.isRegularFile(Path.of(value))) {
            throw new IOException("Provide an absolute DMG as -P" + key);
        }
        return Path.of(value).toRealPath();
    }

    private static Lane lane(String role, Plan plan) throws IOException {
        var selected = TestConfiguration.forRole(role);
        if (plan.stockOemWindows() && !StockOemWindows.PROFILE.equals(selected.configuration().profile()))
            throw new IOException("stock OEM window qualification requires Free A9 6.0.3");
        boolean cluster = plan.needsCandidate();
        return new Lane(role, selected.machineName(), selected.configuration(), "agents".equals(role), cluster);
    }

    private static void executeInExistingSession(Plan plan, EmulatorPreparation session, Candidate previous)
            throws Exception {
        var crashes = new AndroidCrashObservation();
        Path report = Files.createTempFile(session.work, "android-crashes-", ".json");
        try (AutoCloseable retain = () -> RunFiles.write(report, crashes.report())) {
            executeMonitored(plan, session, previous, new java.util.HashMap<>(), crashes);
            if (crashes.hasNewCrashes()) {
                throw new IOException("Voyemu reported new Android fatalities or ANRs; see " + report);
            }
        }
    }

    private static void executeMonitored(Plan plan, EmulatorPreparation session, Candidate previous,
            Map<String, EmulatorCheckReport.Outcome> outcomes, AndroidCrashObservation crashes) throws Exception {
        session.session.observeCrashes(crashes, AndroidCrashObservation.Boundary.CHECKPOINT);
        try (AutoCloseable finalSample = () -> session.session.observeCrashes(
                crashes, AndroidCrashObservation.Boundary.CHECKPOINT)) {
            execute(plan, session, previous, outcomes, crashes);
        }
    }

    private static void execute(Plan plan, EmulatorPreparation session, Candidate previous,
            Map<String, EmulatorCheckReport.Outcome> outcomes, AndroidCrashObservation crashes) throws IOException {
        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(plan.cases().stream().map(test ->
                        DiscoverySelectors.selectMethod(test.type(), test.method())).toList())
                .configurationParameter("junit.jupiter.execution.parallel.enabled", "false")
                .configurationParameter("junit.jupiter.testclass.order.default", "org.junit.jupiter.api.ClassOrderer$OrderAnnotation")
                .build();
        var listener = new SummaryGeneratingListener();
        String sessionId = session.session.session().id();
        var selectedCases = plan.reportCases();
        Set<String> selectedIds = Set.copyOf(plan.caseNames());
        var progress = new HashMap<String, EmulatorCheckReport.Outcome>();
        Path progressFile = Files.createTempDirectory(session.work, "case-progress-").resolve("cases.json");
        RunFiles.write(progressFile, EmulatorCheckReport.progress(sessionId, selectedCases, progress));
        System.out.println("Emulator case progress: " + progressFile);
        var caseListener = new TestExecutionListener() {
            private IOException progressFailure;

            @Override public void executionStarted(TestIdentifier test) {
                record(test, "running", null);
            }
            @Override public void executionSkipped(TestIdentifier test, String reason) {
                record(test, "skipped", reason);
            }
            @Override public void executionFinished(TestIdentifier test, TestExecutionResult result) {
                Throwable failure = result.getThrowable().orElse(null);
                String status = switch (result.getStatus()) {
                    case SUCCESSFUL -> "passed";
                    case ABORTED -> failure instanceof EmulatorFixture.Blocked ? "blocked" : "skipped";
                    case FAILED -> "failed";
                };
                String diagnostic = failure == null ? null : failure.getMessage();
                if (failure != null && (diagnostic == null || diagnostic.isBlank()))
                    diagnostic = failure.getClass().getSimpleName();
                record(test, status, diagnostic);
                if (test.isTest()) {
                    try { session.session.observeCrashes(crashes, AndroidCrashObservation.Boundary.CHECKPOINT); }
                    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                }
            }
            private void record(TestIdentifier test, String status, String diagnostic) {
                if (test.isTest() && test.getSource().orElse(null) instanceof MethodSource method) {
                    String id = method.getClassName() + "." + method.getMethodName();
                    if (!selectedIds.contains(id)) return;
                    var outcome = new EmulatorCheckReport.Outcome(status, diagnostic);
                    progress.put(id, outcome);
                    if (!"running".equals(status)) {
                        outcomes.put(id, outcome);
                        System.out.println("Emulator case " + status + ": " + id);
                    }
                    try {
                        RunFiles.write(progressFile, EmulatorCheckReport.progress(sessionId, selectedCases, progress));
                    } catch (IOException failure) {
                        if (progressFailure == null)
                            progressFailure = new IOException("Cannot save emulator case progress: " + progressFile, failure);
                    }
                }
            }
        };
        EmulatorFixture.bind(session, previous);
        try { LauncherFactory.create().execute(request, listener, caseListener); }
        finally { EmulatorFixture.unbind(); }
        var summary = listener.getSummary();
        Path report = Files.createTempFile(session.work, "junit-", ".log");
        try (var out = new PrintWriter(Files.newBufferedWriter(report))) {
            summary.printTo(out);
            summary.printFailuresTo(out);
            for (var failure : summary.getFailures()) failure.getException().printStackTrace(out);
        }
        JsonObject result = new JsonObject();
        JsonArray selected = new JsonArray();
        plan.cases().forEach(test -> selected.add(test.name()));
        result.add("selected", selected);
        result.addProperty("session", session.session.session().id());
        result.addProperty("passed", summary.getTestsSucceededCount());
        result.addProperty("failed", summary.getTestsFailedCount());
        result.addProperty("skipped", summary.getTestsSkippedCount() + summary.getTestsAbortedCount());
        result.addProperty("report", report.toString());
        result.addProperty("caseProgress", progressFile.toString());
        RunFiles.write(report.resolveSibling(report.getFileName() + ".json"), result);
        if (summary.getTestsSucceededCount() != plan.cases().size() || summary.getTotalFailureCount() != 0) {
            var failure = new IOException("Emulator cases did not all pass. See " + report);
            if (caseListener.progressFailure != null) failure.addSuppressed(caseListener.progressFailure);
            throw failure;
        }
        if (caseListener.progressFailure != null) throw caseListener.progressFailure;
        System.out.println("Emulator cases passed: " + report);
    }

    static Plan select(String suite, String pattern) throws Exception {
        List<String> suites = switch (suite == null ? "all" : suite) {
            case "all" -> ORDER;
            case "installer" -> ORDER.stream().filter(group -> !group.startsWith("agent-")).toList();
            case "agents" -> ORDER.stream().filter(group -> group.startsWith("agent-")).toList();
            default -> {
                if (!SUITES.containsKey(suite)) throw new IOException("Unknown emulator suite " + suite);
                yield List.of(suite);
            }
        };
        Pattern matcher = pattern == null ? null : Pattern.compile(
                java.util.Arrays.stream(pattern.split("\\*", -1)).map(Pattern::quote).collect(java.util.stream.Collectors.joining(".*")));
        List<Case> selected = new ArrayList<>();
        for (String group : suites) {
            for (String name : SUITES.get(group)) {
                Class<?> type = Class.forName(name);
                for (var method : java.util.Arrays.stream(type.getDeclaredMethods())
                        .filter(candidate -> candidate.isAnnotationPresent(Test.class))
                        .sorted(Comparator.comparingInt((java.lang.reflect.Method candidate) -> {
                            // Match the explicit last Settings case in JUnit execution.
                            var order = "agent-settings".equals(group)
                                    ? candidate.getAnnotation(org.junit.jupiter.api.Order.class) : null;
                            return order == null ? org.junit.jupiter.api.Order.DEFAULT : order.value();
                        }).thenComparing(java.lang.reflect.Method::getName)).toList()) {
                    var test = new Case(group, type, method);
                    if (matcher == null || List.of(test.name(), type.getName(), type.getSimpleName(),
                            type.getSimpleName() + "." + method.getName()).stream().anyMatch(value -> matcher.matcher(value).matches())) {
                        selected.add(test);
                    }
                }
            }
        }
        if (selected.isEmpty()) throw new IOException("No emulator tests match the selection");
        boolean requireAll = pattern != null || (suite != null && SUITES.containsKey(suite));
        return new Plan(List.copyOf(selected), requireAll);
    }
}
