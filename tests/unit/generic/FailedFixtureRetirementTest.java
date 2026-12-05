package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;

class FailedFixtureRetirementTest {
    private static final String BOOT = "12345678-1234-1234-1234-123456789abc";
    private static final String OBSERVATIONS = "observations-00000000-0000-4000-8000-000000000001";
    private static final String INSTALL_FAILURE = "installer reported terminal failure: Install failed: "
            + "QNX prior authority unknown: sh: <stdin>[1]: /data/voboost/voboost-inject: not found; recovery authority retained";
    @TempDir Path directory;

    @Test
    void replacementRecordPermitsOnlyFreshStockQualification() throws Exception {
        Path leases = directory.resolve("leases");
        Path machine = Files.createDirectory(directory.resolve("machine"));
        Path previousWork = RunFiles.directory(directory.resolve("previous"));
        var previous = RunFiles.parse("""
                {"schemaVersion":1,"runId":"c4d19f46-0303-4ce2-aa77-923f78ff496c","state":"retired-failed"}
                """);
        previous.addProperty("machine", machine.toString());
        previous.addProperty("work", previousWork.toString());
        var retired = RunFiles.parse("""
                {"schemaVersion":1,"disposition":"retired-failed","acceptance":"FAILED",
                "operationResolution":"retained","baselineRequired":true,
                "replacement":{"previousSessionId":"55555555555555555555555555555555",
                "package":"ru.voboost.tests.launcherfixture"}}
                """);
        retired.add("machine", previous.get("machine"));
        retired.add("runId", previous.get("runId"));
        RunFiles.write(previousWork.resolve("run.json"), previous);
        RunFiles.write(previousWork.resolve("retirement.json"), retired);
        Path owner;
        try (var lease = MachineLease.acquire(leases, machine)) {
            owner = lease.directory().resolve("owner.json");
            RunFiles.write(owner, previous);
        }

        Path nextWork = RunFiles.directory(directory.resolve("next"));
        try (var run = ProductRun.openForStockQualification(leases, machine, nextWork, null,
                "a".repeat(64))) {
            assertTrue(run.stockQualificationPending());
            assertEquals(previous, RunFiles.read(owner));
            assertThrows(IOException.class,
                    () -> run.reserve(ProductRun.Kind.INSTALL, new JsonObject()));
        }
        assertEquals(previous, RunFiles.read(owner));
    }

    @Test
    void retiresOnlyTheCorrelatedFailedFixtureInstallationAndPreservesItsOutcome() throws Exception {
        var harness = new OwnedSessionTest();
        harness.directory = directory;
        var fixture = harness.new Fixture();
        Path check = RunFiles.directory(directory.resolve("check-123"));
        Path lane = RunFiles.directory(check.resolve("agents"));
        Path work = RunFiles.directory(lane.resolve("session-456"));
        Path leases = directory.resolve("leases");
        fixture.work = work.resolve("session");
        ProductRun failed = ProductRun.open(leases, fixture.machine, work);
        var session = failed.start(new VoyemuClient(fixture), "profile", false, false).session().id();
        Path fixtureOwner = work.resolve("fixture-owner.json");
        var input = RunFiles.parse("""
                {"phase":"fixture-install","device":"emulator-5574","package":"ru.voboost.tests.launcherfixture"}
                """);
        input.addProperty("owner", fixtureOwner.toString());
        var fixtureRecord = RunFiles.parse("""
                {"schemaVersion":1,"state":"installing","initialPresent":false}
                """);
        fixtureRecord.add("package", input.get("package"));
        fixtureRecord.add("serial", input.get("device"));
        fixtureRecord.addProperty("sessionId", session);
        fixtureRecord.addProperty("initialBoot", BOOT);
        RunFiles.write(fixtureOwner, fixtureRecord);
        Path operation;
        try (var pending = failed.reserve(ProductRun.Kind.CONFIGURE, input)) {
            pending.observePriorBoot(BOOT);
            pending.dispatch();
            operation = pending.receiptPath();
        }
        assertThrows(IOException.class, failed::close);
        byte[] originalOperation = Files.readAllBytes(operation);

        Path reportFile = check.resolve("report.json");
        var report = RunFiles.parse("""
                {"schemaVersion":1,"status":"failed","lanes":{"agents":{"status":"failed","stage":"test"}}}
                """);
        var result = report.getAsJsonObject("lanes").getAsJsonObject("agents");
        result.addProperty("machine", fixture.machine.toRealPath().toString());
        result.addProperty("sessionWork", work.toString());
        result.addProperty("session", "f".repeat(32));
        RunFiles.write(reportFile, report);
        var foreign = ProductRun.resumeForRetirement(leases, fixture.machine, work);
        assertThrows(IOException.class, foreign::retireRebuiltFixture);
        assertThrows(IOException.class, foreign::close);
        assertFalse(Files.exists(work.resolve("retirement.json")));

        result.addProperty("session", session);
        RunFiles.write(reportFile, report);
        byte[] originalReport = Files.readAllBytes(reportFile);
        try (var retired = ProductRun.resumeForRetirement(leases, fixture.machine, work)) {
            var disposition = RunFiles.read(retired.retireRebuiltFixture());
            assertEquals("FAILED", disposition.get("acceptance").getAsString());
            assertEquals(session, disposition.getAsJsonObject("replacement").get("previousSessionId").getAsString());
        }
        assertArrayEquals(originalOperation, Files.readAllBytes(operation));
        assertArrayEquals(originalReport, Files.readAllBytes(reportFile));
        assertFalse(fixture.ops.contains("session.stop"));
    }

    private OwnedSessionTest.Fixture failedRun() throws Exception {
        OwnedSessionTest harness = new OwnedSessionTest();
        harness.directory = directory;
        OwnedSessionTest.Fixture fixture = harness.new Fixture();
        Path work = RunFiles.directory(directory.resolve("run"));
        fixture.work = work.resolve("session");
        ProductRun run = ProductRun.open(directory.resolve("leases"), fixture.machine, work);
        run.start(new VoyemuClient(fixture), "profile", false, false);
        JsonObject input = new JsonObject();
        input.addProperty("manifest", "a".repeat(64));
        input.addProperty("device", "emulator-5554");
        input.addProperty("priorBoot", "12345678-1234-1234-1234-123456789abc");
        JsonObject proof = input.deepCopy();
        proof.addProperty("schemaVersion", 1);
        proof.addProperty("resolution", "failed-reconciled");
        proof.addProperty("acceptance", "FAILED");
        proof.addProperty("functionalAcceptance", false);
        proof.addProperty("bootId", "22345678-1234-1234-1234-123456789abc");
        proof.addProperty("nativePhase", "install-complete");
        proof.addProperty("nativeOutcome", "complete");
        proof.addProperty("diagnostic",
                "Install failed: installed content identity is unavailable");
        Path evidence = work.resolve("failure.json");
        RunFiles.write(evidence, proof);
        try (var install = run.reserve(ProductRun.Kind.INSTALL, input)) {
            install.dispatch();
            install.failInstall(evidence);
        }
        input.addProperty("phase", "failed-install-cleanup");
        try (var uninstall = run.reserve(ProductRun.Kind.UNINSTALL, input)) {
            uninstall.dispatch();
        }
        assertThrows(IOException.class, run::close);
        return fixture;
    }

    private OwnedSession resume(OwnedSessionTest.Fixture fixture) throws Exception {
        return OwnedSession.resume(new VoyemuClient(fixture), "profile", fixture.machine,
                fixture.work);
    }

    private OwnedSessionTest.Fixture failedInitialInstall() throws Exception {
        return failedInitialInstall("installer", false);
    }

    private OwnedSessionTest.Fixture failedInitialInstall(String role, boolean clearedPrevious) throws Exception {
        var harness = new OwnedSessionTest();
        harness.directory = directory;
        var fixture = harness.new Fixture();
        Path check = RunFiles.directory(directory.resolve("check-123"));
        Path lane = RunFiles.directory(check.resolve(role));
        Path work = RunFiles.directory(lane.resolve("session-456"));
        fixture.work = work.resolve("session");
        ProductRun run = ProductRun.open(directory.resolve("leases"), fixture.machine, work);
        run.start(new VoyemuClient(fixture), "profile", false, false);
        JsonObject input = RunFiles.parse("""
                {"device":"emulator-5574","phase":"first"}
                """);
        input.addProperty("manifest", "a".repeat(64));
        if (clearedPrevious) {
            JsonObject removal = input.deepCopy();
            removal.addProperty("phase", "preparation");
            Path absence = work.resolve("preparation-absence.json");
            RunFiles.write(absence, RunFiles.parse("{\"android\":\"absent\",\"qnx\":\"verified\"}"));
            try (var uninstall = run.reserve(ProductRun.Kind.UNINSTALL, removal)) {
                uninstall.observePriorBoot(BOOT);
                uninstall.dispatch();
                uninstall.complete(absence);
            }
        }
        Path observations = RunFiles.directory(work.resolve(OBSERVATIONS));
        Path stdout = Files.createFile(observations.resolve("cli-15.out"));
        Path stderr = Files.writeString(observations.resolve("cli-15.err"), """
                {"schemaVersion":1,"sequence":1,"timestamp":"2026-11-28T15:19:30.000Z","source":{"kind":"installer","id":"desktop"},"level":"error","component":"installer","message":"%s","fields":{}}
                """.formatted(INSTALL_FAILURE.substring("installer reported terminal failure: ".length())));
        JsonObject bootObservation = new JsonObject();
        bootObservation.addProperty("schemaVersion", 1);
        bootObservation.addProperty("serial", "emulator-5574");
        bootObservation.addProperty("body", "bootCompleted=1\nbootId=" + BOOT + "\nenforcing=Enforcing\noperation:\n");
        RunFiles.write(observations.resolve("cli-13.out"), bootObservation);
        RunFiles.write(observations.resolve("cli-13.out.timing.json"), RunFiles.parse("""
                {"schemaVersion":1,"startedAt":"2026-11-28T15:19:20Z","exitedAt":"2026-11-28T15:19:22Z",
                "monotonicElapsedNanos":2000000000,"scope":"launch-through-exit-observation","status":"exited","exit":0}
                """));
        RunFiles.write(observations.resolve("cli-15.out.timing.json"), RunFiles.parse("""
                {"schemaVersion":1,"startedAt":"2026-11-28T15:19:23Z","exitedAt":"2026-11-28T15:19:32Z",
                "monotonicElapsedNanos":9000000000,"scope":"launch-through-exit-observation","status":"exited","exit":1}
                """));
        var command = java.util.List.of(check.resolve("candidate/volume/Voboost Installer.app/Contents/MacOS/voboost-installer").toString(),
                "--install", "--device", "emulator-5574");
        try (var install = run.reserve(ProductRun.Kind.INSTALL, input)) {
            install.observePriorBoot(BOOT);
            install.dispatch();
            install.process(command, stdout, stderr);
        }
        assertThrows(IOException.class, run::close);

        JsonObject exit = RunFiles.parse("""
                {"schemaVersion":1,"exit":1,"acceptanceVerified":false,"baseLifecycle":"failed"}
                """);
        var args = new com.google.gson.JsonArray();
        command.forEach(args::add);
        exit.add("command", args);
        exit.addProperty("diagnostic", "java.io.IOException: " + INSTALL_FAILURE);
        RunFiles.write(observations.resolve("cli-15.out.exit.json"), exit);

        JsonObject report = RunFiles.parse("""
                {"schemaVersion":1,"status":"failed","lanes":{"installer":{"status":"failed","stage":"test"}},
                "cases":[{"id":"ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.installsUninstallsReinstallsRebootsAndNormallyUninstalls",
                "role":"installer","status":"failed"}]}
                """);
        report.addProperty("manifest", "a".repeat(64));
        JsonObject laneResult = report.getAsJsonObject("lanes").getAsJsonObject("installer");
        laneResult.addProperty("machine", fixture.machine.toRealPath().toString());
        laneResult.addProperty("session", OwnedSessionTest.SESSION);
        report.getAsJsonArray("cases").get(0).getAsJsonObject().addProperty("diagnostic", INSTALL_FAILURE);
        if ("agents".equals(role)) {
            laneResult.addProperty("stage", "prepare");
            laneResult.addProperty("diagnostic", "java.io.IOException: " + INSTALL_FAILURE);
            report.getAsJsonObject("lanes").remove("installer");
            report.getAsJsonObject("lanes").add("agents", laneResult);
            var test = report.getAsJsonArray("cases").get(0).getAsJsonObject();
            test.addProperty("role", "agents");
            test.addProperty("status", "not-run");
            test.remove("diagnostic");
        }
        RunFiles.write(check.resolve("report.json"), report);
        return fixture;
    }

    @Test
    void retiresFailedAgentPreparationAfterVerifiedRemoval() throws Exception {
        var fixture = failedInitialInstall("agents", true);
        resume(fixture).close();
        Path work = fixture.work.getParent();
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            JsonObject disposition = RunFiles.read(run.importExistingStop(resume(fixture)));
            assertEquals("FAILED", disposition.get("acceptance").getAsString());
            assertTrue(disposition.get("baselineRequired").getAsBoolean());
        }
        assertEquals("unknown", RunFiles.read(work.resolve("operations/000002/operation.json")).get("state").getAsString());
    }

    @Test
    void rejectsAgentPreparationAfterRemovalFromADifferentCandidate() throws Exception {
        var fixture = failedInitialInstall("agents", true);
        resume(fixture).close();
        Path work = fixture.work.getParent();
        Path previous = work.resolve("operations/000001/operation.json");
        var removal = RunFiles.read(previous);
        removal.getAsJsonObject("input").addProperty("manifest", "b".repeat(64));
        RunFiles.write(previous, removal);
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            assertThrows(IOException.class, () -> run.importExistingStop(resume(fixture)));
            run.releaseLease();
        }
        assertFalse(Files.exists(work.resolve("retirement.json")));
    }

    @Test
    void stoppedInitialInstallRetainsUnknownOperationAndFailedReport() throws Exception {
        var fixture = failedInitialInstall();
        resume(fixture).close();
        Path work = fixture.work.getParent();
        Path operation = work.resolve("operations/000001/operation.json");
        Path report = work.getParent().getParent().resolve("report.json");
        byte[] oldOperation = Files.readAllBytes(operation);
        byte[] oldReport = Files.readAllBytes(report);
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            JsonObject disposition = RunFiles.read(run.importExistingStop(resume(fixture)));
            assertEquals("FAILED", disposition.get("acceptance").getAsString());
            assertEquals("retained", disposition.get("operationResolution").getAsString());
            assertTrue(disposition.get("baselineRequired").getAsBoolean());
        }
        assertArrayEquals(oldOperation, Files.readAllBytes(operation));
        assertArrayEquals(oldReport, Files.readAllBytes(report));
        assertThrows(IOException.class, () -> ProductRun.open(directory.resolve("leases"),
                fixture.machine, RunFiles.directory(directory.resolve("new-run"))));
        assertThrows(IOException.class, () -> ProductRun.resume(directory.resolve("leases"),
                fixture.machine, work));
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }

    @Test
    void stoppedInitialInstallWithMissingTerminalExitKeepsOriginalOwner() throws Exception {
        var fixture = failedInitialInstall();
        resume(fixture).close();
        Path work = fixture.work.getParent();
        Files.delete(work.resolve(OBSERVATIONS).resolve("cli-15.out.exit.json"));
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            assertThrows(IOException.class, () -> run.importExistingStop(resume(fixture)));
            run.releaseLease();
        }
        assertFalse(Files.exists(work.resolve("retirement.json")));
        assertEquals("operation", RunFiles.read(work.resolve("run.json")).get("state").getAsString());
    }

    @Test
    void stoppedInitialInstallWithForeignReportKeepsOriginalOwner() throws Exception {
        var fixture = failedInitialInstall();
        resume(fixture).close();
        Path work = fixture.work.getParent();
        Path path = work.getParent().getParent().resolve("report.json");
        JsonObject report = RunFiles.read(path);
        report.getAsJsonObject("lanes").getAsJsonObject("installer").addProperty("session", "d".repeat(32));
        RunFiles.write(path, report);
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            assertThrows(IOException.class, () -> run.importExistingStop(resume(fixture)));
            run.releaseLease();
        }
        assertFalse(Files.exists(work.resolve("retirement.json")));
        assertEquals("operation", RunFiles.read(work.resolve("run.json")).get("state").getAsString());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"prior boot", "terminal log", "process timing"})
    void stoppedInitialInstallWithContradictoryEvidenceKeepsOriginalOwner(String contradiction) throws Exception {
        var fixture = failedInitialInstall();
        resume(fixture).close();
        Path work = fixture.work.getParent();
        Path observations = work.resolve(OBSERVATIONS);
        switch (contradiction) {
            case "prior boot" -> {
                Path path = observations.resolve("cli-13.out");
                JsonObject observed = RunFiles.read(path);
                observed.addProperty("body", observed.get("body").getAsString().replace(BOOT,
                        "22345678-1234-1234-1234-123456789abc"));
                RunFiles.write(path, observed);
            }
            case "terminal log" -> Files.writeString(observations.resolve("cli-15.err"), "");
            case "process timing" -> {
                Path path = observations.resolve("cli-15.out.timing.json");
                JsonObject timing = RunFiles.read(path);
                timing.addProperty("status", "interrupted");
                RunFiles.write(path, timing);
            }
            default -> throw new AssertionError(contradiction);
        }
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"), fixture.machine, work)) {
            assertThrows(IOException.class, () -> run.importExistingStop(resume(fixture)));
            run.releaseLease();
        }
        assertFalse(Files.exists(work.resolve("retirement.json")));
        assertEquals("operation", RunFiles.read(work.resolve("run.json")).get("state").getAsString());
    }

    @Test
    void existingStopRetiresFailureWithoutChangingOperationsOrAllowingOldBaseline()
            throws Exception {
        var fixture = failedRun();
        resume(fixture).close(); // Trusted operator stop, before registration.
        Path work = directory.resolve("run");
        Path installRecord = work.resolve("operations/000001/operation.json");
        Path uninstallRecord = work.resolve("operations/000002/operation.json");
        byte[] install = Files.readAllBytes(installRecord);
        byte[] uninstall = Files.readAllBytes(uninstallRecord);
        try (var run = ProductRun.resumeForRetirement(directory.resolve("leases"),
                fixture.machine, work)) {
            assertThrows(IOException.class,
                    () -> run.pending().complete(work.resolve("failure.json")));
            assertThrows(IOException.class, () -> run.pending().dispatch());
            Path proof = run.importExistingStop(resume(fixture));
            assertTrue(RunFiles.read(proof).get("baselineRequired").getAsBoolean());
            assertEquals("FAILED", RunFiles.read(proof).get("acceptance").getAsString());
        }
        assertArrayEquals(install, Files.readAllBytes(installRecord));
        assertArrayEquals(uninstall, Files.readAllBytes(uninstallRecord));
        assertEquals("retired-failed",
                RunFiles.read(work.resolve("run.json")).get("state").getAsString());
        assertThrows(IOException.class, () -> ProductRun.resume(directory.resolve("leases"),
                fixture.machine, work));
        assertThrows(IOException.class, () -> ProductRun.open(directory.resolve("leases"),
                fixture.machine, RunFiles.directory(directory.resolve("new-run"))));
        try (var repeat = ProductRun.resumeForRetirement(directory.resolve("leases"),
                fixture.machine, work)) {
            repeat.importExistingStop(resume(fixture));
        }
        assertEquals(1, fixture.ops.stream().filter("session.start"::equals).count());
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }

    @Test
    void liveSessionCannotBeRetiredByImportAndDoesNotTriggerStop() throws Exception {
        var fixture = failedRun();
        ProductRun run = ProductRun.resumeForRetirement(directory.resolve("leases"),
                fixture.machine, directory.resolve("run"));
        assertThrows(IOException.class, () -> run.importExistingStop(resume(fixture)));
        assertFalse(Files.exists(directory.resolve("run/retirement.json")));
        assertThrows(IOException.class, run::close);
        assertFalse(fixture.ops.contains("session.stop"));
    }

    @Test
    void foreignLookupCannotManufactureRetirementOrReplayStop() throws Exception {
        var fixture = failedRun();
        resume(fixture).close();
        fixture.foreignLookup = true;
        assertThrows(IOException.class, () -> resume(fixture));
        assertFalse(Files.exists(directory.resolve("run/retirement.json")));
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }
    @Test
    void unverifiedCleanupCannotBeImportedOrCauseASecondStop() throws Exception {
        var fixture = failedRun();
        resume(fixture).close();
        VoyemuClient client = new VoyemuClient((bytes, timeout) -> {
            var result = fixture.execute(bytes, timeout);
            JsonObject request = RunFiles.parse(bytes);
            if (!"operation.get".equals(request.get("op").getAsString())) return result;
            JsonObject response = RunFiles.parse(result.stdout());
            JsonObject record = response.getAsJsonObject("result");
            if ("session.stop".equals(record.get("op").getAsString())) {
                record.getAsJsonObject("response").getAsJsonObject("result")
                        .getAsJsonObject("cleanup").addProperty("verified", false);
            }
            return new VoyemuClient.ProcessResult(result.exitCode(), result.timedOut(),
                    response.toString(), result.stderr());
        });
        assertThrows(IOException.class, () -> OwnedSession.resume(client, "profile",
                fixture.machine, fixture.work));
        assertFalse(Files.exists(directory.resolve("run/retirement.json")));
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }
    @Test
    void unknownStopLookupNeverDispatchesAnotherStopOrRetiresTheFixture() throws Exception {
        var fixture = failedRun();
        resume(fixture).close();
        VoyemuClient client = new VoyemuClient((bytes, timeout) -> {
            JsonObject request = RunFiles.parse(bytes);
            if ("operation.get".equals(request.get("op").getAsString())) {
                JsonObject original = fixture.retained.get(request.getAsJsonObject("target")
                        .get("request_id").getAsString());
                if (original != null && "session.stop".equals(original.get("op").getAsString())) {
                    return new VoyemuClient.ProcessResult(null, true, "", "lookup unavailable");
                }
            }
            return fixture.execute(bytes, timeout);
        });
        assertThrows(IOException.class, () -> OwnedSession.resume(client, "profile",
                fixture.machine, fixture.work));
        assertFalse(Files.exists(directory.resolve("run/retirement.json")));
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }
}
