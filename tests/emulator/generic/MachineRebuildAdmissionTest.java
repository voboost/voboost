package ru.voboost.tests;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.HostVoyemu;
import ru.voboost.voyemu.MachineInstance;
import ru.voboost.voyemu.MachineLease;
import ru.voboost.voyemu.MachineReadiness;
import ru.voboost.voyemu.OwnedSession;

/**
 * Host regressions of the admission of a rebuilt machine at the canonical path of a retained unknown operation.
 *
 * <p>The evidence is the one the standard interfaces state: the manifest digest in the Voyemu start receipt of the
 * stopped session, the manifest now at the path, the Voyemu stop receipt and the failed check report. The journal is
 * real; only Voyemu is a substitute. A same instance, an active owner, a live session and incomplete or stale
 * evidence stay {@code BLOCKED}, and the old operation keeps its {@code unknown} outcome in every case.
 */
class MachineRebuildAdmissionTest {
    private static final String BOOT = "12345678-1234-1234-1234-123456789abc";
    private static final String MANIFEST = "a".repeat(64);
    private static final String FAULT_CASE = ProductRun.RUNTIME_FAULT_CASE;
    private static final String RETAINED = "{\"schema\":1,\"kind\":\"portable-guest-runtime\",\"profile\":\"profile\",\"qnx\":{}}";
    private static final String REBUILT = "{\"schema\":1,\"kind\":\"portable-guest-runtime\",\"profile\":\"profile\",\"qnx\":{},\"build\":2}";
    private static final String REBUILT_AGAIN = "{\"schema\":1,\"kind\":\"portable-guest-runtime\",\"profile\":\"profile\",\"qnx\":{},\"build\":3}";
    private static final Set<String> DISPOSITION = Set.of("schemaVersion", "runId", "machine", "disposition",
            "acceptance", "operationResolution", "baselineRequired", "report", "replacement", "diagnostics");
    private static final AtomicInteger CHECKS = new AtomicInteger(100);

    @TempDir Path directory;

    /** A failed installer lane whose only operation is unknown, started on the instance described by {@code manifest}. */
    private final class Fault {
        final Path machine, work, operation, owner, report, leases;
        final HostVoyemu voyemu;

        /** {@code reportedDigest} false makes the start receipt of the retained session state no digest. */
        Fault(String name, String manifest, boolean reportedDigest, boolean reboot) throws Exception {
            machine = Files.createDirectory(directory.resolve(name + "-machine")).toRealPath();
            Files.writeString(machine.resolve("runtime.json"), manifest);
            voyemu = new HostVoyemu(machine, "profile");
            voyemu.digest = reportedDigest ? HostVoyemu.Digest.MANIFEST : HostVoyemu.Digest.NONE;
            Path lane = RunFiles.directory(RunFiles.directory(directory.resolve("check-" + CHECKS.incrementAndGet()))
                    .resolve("installer"));
            work = RunFiles.directory(lane.resolve("session-456")).toRealPath();
            leases = RunFiles.directory(directory.resolve("leases"));
            Path observations = RunFiles.directory(work.resolve("observations-1"));
            Path out = Files.createFile(observations.resolve("cli-37.out"));
            Path err = Files.writeString(observations.resolve("cli-37.err"), "Emulator acceptance failed: emulator operation failed (Some(73))\n");
            ProductRun run = ProductRun.open(leases, machine, work);
            try (run) {
                run.start(voyemu.client(), "profile", false, false);
                JsonObject input = RunFiles.parse(reboot
                        ? "{\"phase\":\"stock-policy-witness\",\"device\":\"emulator-5574\"}"
                        : "{\"phase\":\"degrade-installed-runtime\",\"device\":\"emulator-5574\"}");
                input.addProperty("manifest", MANIFEST);
                try (var pending = run.reserve(reboot ? ProductRun.Kind.REBOOT : ProductRun.Kind.CONFIGURE, input)) {
                    pending.observePriorBoot(BOOT);
                    pending.dispatch();
                    pending.process(List.of("/host/emulator-driver", "--emulator-check", "request-36.json",
                            "--device", "emulator-5574"), out, err);
                    operation = pending.receiptPath();
                }
                // The nonterminal operation keeps the machine owner: this is the retained block.
                assertThrows(IOException.class, run::close);
            }
            try (var lease = MachineLease.acquire(leases, machine)) {
                owner = lease.directory().resolve("owner.json");
            }
            report = work.getParent().getParent().resolve("report.json");
            if (!reboot) writeReport(voyemu.session(), true);
        }

        /** The failed check report of the installer lane; without {@code failedCase} its case did not fail. */
        void writeReport(String session, boolean failedCase) throws IOException {
            JsonObject report = RunFiles.parse(failedCase
                    ? "{\"schemaVersion\":1,\"status\":\"failed\",\"cases\":[{\"id\":\"" + FAULT_CASE
                      + "\",\"role\":\"installer\",\"status\":\"failed\",\"diagnostic\":\"packaged CLI failed\"}]}"
                    : "{\"schemaVersion\":1,\"status\":\"failed\",\"cases\":[]}");
            report.addProperty("manifest", MANIFEST);
            JsonObject lane = RunFiles.parse("{\"status\":\"failed\",\"stage\":\"test\"}");
            lane.addProperty("machine", machine.toString());
            lane.addProperty("sessionWork", work.toString());
            lane.addProperty("session", session);
            report.add("lanes", RunFiles.parse("{\"installer\":" + lane + "}"));
            RunFiles.write(this.report, report);
        }

        String digest() throws IOException { return MachineInstance.current(machine).manifestSha256(); }

        void rebuild(String manifest) throws IOException { Files.writeString(machine.resolve("runtime.json"), manifest); }

        long starts() { return voyemu.ops.stream().filter("session.start"::equals).count(); }

        long stops() { return voyemu.ops.stream().filter("session.stop"::equals).count(); }
    }

    @FunctionalInterface interface Attempt<T> { T run(ProductRun run) throws Exception; }

    /** Resumes the retained run for retirement and releases its lease even when the registration is refused. */
    private static <T> T registering(Fault fault, Attempt<T> body) throws Exception {
        ProductRun run = ProductRun.resumeForRetirement(fault.leases, fault.machine, fault.work);
        try {
            return body.run(run);
        } finally {
            run.releaseLease();
        }
    }

    /** The operator path of {@code retireFailedFixture} for this phase: Voyemu verifies the stop, then the replacement is registered. */
    private static Path register(Fault fault) throws Exception {
        return registering(fault, run -> {
            assertTrue(run.retainsRuntimeFault(), "the retained fault must be recognized before any Voyemu call");
            var stopped = OwnedSession.verifyStoppedForRetirement(fault.voyemu.client(), "profile", fault.machine,
                    fault.work.resolve("session"));
            return run.retireRebuiltRuntime(stopped);
        });
    }

    private static JsonObject nextRecord(Fault fault, Path work) {
        JsonObject record = new JsonObject();
        record.addProperty("schemaVersion", 1);
        record.addProperty("runId", UUID.randomUUID().toString());
        record.addProperty("machine", fault.machine.toString());
        record.addProperty("work", work.toString());
        record.addProperty("state", "starting");
        return record;
    }

    @Test void sameInstanceStaysBlockedEvenAfterTheSessionStopped() throws Exception {
        var fault = new Fault("same", RETAINED, true, false);
        String digest = fault.digest();
        fault.voyemu.stopped = true;
        byte[] operation = Files.readAllBytes(fault.operation);
        byte[] owner = Files.readAllBytes(fault.owner);
        registering(fault, run -> {
            var stopped = OwnedSession.verifyStoppedForRetirement(fault.voyemu.client(), "profile", fault.machine,
                    fault.work.resolve("session"));
            var failure = assertThrows(IOException.class, () -> run.retireRebuiltRuntime(stopped));
            assertTrue(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
            assertTrue(failure.getMessage().contains("the instance the retained session ran on"), failure.getMessage());
            assertTrue(failure.getMessage().contains("(Voyemu manifest " + digest + ")"), failure.getMessage());
            return null;
        });
        assertFalse(Files.exists(fault.work.resolve("retirement.json")));
        assertArrayEquals(operation, Files.readAllBytes(fault.operation));
        assertArrayEquals(owner, Files.readAllBytes(fault.owner));
        assertEquals("unknown", RunFiles.read(fault.operation).get("state").getAsString());
        var blocked = assertThrows(IOException.class,
                () -> MachineReadiness.requireQuiescent(fault.leases, fault.machine, "test"));
        assertTrue(blocked.getMessage().contains("BLOCKED: a nonterminal product operation"), blocked.getMessage());
        assertTrue(blocked.getMessage().contains(
                "machineInstance: same instance as the retained session (Voyemu manifest " + digest + ")"), blocked.getMessage());
        assertThrows(IOException.class, () -> ProductRun.open(fault.leases, fault.machine,
                RunFiles.directory(directory.resolve("plain"))));
        assertEquals(1, fault.starts());
        assertEquals(1, fault.stops());
    }

    @Test void anotherInstanceIsRegisteredAndAdmittedOnlyThroughTheStockQualificationOfANewSession() throws Exception {
        var fault = new Fault("rebuilt", RETAINED, true, false);
        String retained = fault.digest();
        String oldSession = fault.voyemu.session();
        String oldRun = RunFiles.read(fault.owner).get("runId").getAsString();
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        String rebuilt = fault.digest();
        assertNotEquals(retained, rebuilt);
        byte[] operation = Files.readAllBytes(fault.operation);

        Path retirement = register(fault);

        JsonObject disposition = RunFiles.read(retirement);
        assertEquals(DISPOSITION, disposition.keySet());
        assertEquals("retired-failed", disposition.get("disposition").getAsString());
        assertEquals("FAILED", disposition.get("acceptance").getAsString());
        assertEquals("retained", disposition.get("operationResolution").getAsString());
        assertTrue(disposition.get("baselineRequired").getAsBoolean());
        JsonObject replacement = disposition.getAsJsonObject("replacement");
        assertEquals(Set.of("previousSessionId", "previousManifestSha256", "manifestSha256"), replacement.keySet());
        assertEquals(oldSession, replacement.get("previousSessionId").getAsString());
        assertEquals(retained, replacement.get("previousManifestSha256").getAsString());
        assertEquals(rebuilt, replacement.get("manifestSha256").getAsString());
        assertArrayEquals(operation, Files.readAllBytes(fault.operation));
        assertEquals("unknown", RunFiles.read(fault.operation).get("state").getAsString());
        JsonObject retiredOwner = RunFiles.read(fault.owner);
        assertEquals("retired-failed", retiredOwner.get("state").getAsString());
        assertEquals(oldRun, retiredOwner.get("runId").getAsString());
        assertEquals(1, fault.starts());

        // The readiness guard releases the lease to the stock qualification; a plain run still cannot take it over.
        assertDoesNotThrow(() -> MachineReadiness.requireQuiescent(fault.leases, fault.machine, "test"));
        assertThrows(IOException.class, () -> ProductRun.open(fault.leases, fault.machine,
                RunFiles.directory(directory.resolve("plain"))));

        // The next check opens a qualification run; the retired owner stays until the stock proof is published.
        Path next = RunFiles.directory(directory.resolve("next")).toRealPath();
        fault.voyemu.stopped = false;
        var run = ProductRun.openForStockQualification(fault.leases, fault.machine, next, null, MANIFEST,
                fault.voyemu.client(), "profile");
        assertTrue(run.stockQualificationPending());
        assertThrows(IOException.class, () -> run.reserve(ProductRun.Kind.INSTALL, new JsonObject()));
        assertEquals(retiredOwner, RunFiles.read(fault.owner));
        var owned = run.start(fault.voyemu.client(), "profile", true, true);
        String newSession = fault.voyemu.session();
        assertNotEquals(oldSession, newSession);
        assertEquals(rebuilt, owned.machineManifestSha256());
        run.releaseLease();
        assertEquals(retiredOwner, RunFiles.read(fault.owner));
        assertArrayEquals(operation, Files.readAllBytes(fault.operation));
    }

    @Test void theStockProofPublishesTheNewOwnerAndTheOldOperationStaysUnknown() throws Exception {
        var fault = new Fault("publish", RETAINED, true, false);
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        String rebuilt = fault.digest();
        String oldSession = fault.voyemu.session();
        byte[] operation = Files.readAllBytes(fault.operation);
        Path retirement = register(fault);
        JsonObject previous = RunFiles.read(fault.owner);
        assertEquals(fault.report.toString(), RunFiles.read(retirement).get("report").getAsString());

        // The stock proof of a new session on the registered instance is what publishes the new owner.
        Path qualified = RunFiles.directory(directory.resolve("qualified")).toRealPath();
        JsonObject next = nextRecord(fault, qualified);
        Path evidence = Files.createFile(qualified.resolve("stock-proof.json"));
        var qualification = StockFixtureQualification.reserve(fault.owner, previous, next, MANIFEST,
                fault.voyemu.client(), "profile");
        String session = "9".repeat(32);
        qualification.requireNewSession(session);
        qualification.requireCurrentInstance(rebuilt);
        assertThrows(IOException.class, () -> qualification.requireNewSession(oldSession));
        assertThrows(IOException.class, () -> qualification.requireCurrentInstance("5".repeat(64)));
        assertThrows(IOException.class, () -> qualification.requireCurrentInstance(null));
        assertEquals(previous, RunFiles.read(fault.owner));
        qualification.publish(next, session, evidence);

        assertEquals(next, RunFiles.read(fault.owner));
        JsonObject proof = RunFiles.read(qualified.resolve("stock-qualification.json"));
        assertEquals(previous.get("runId"), proof.get("previousRunId"));
        assertEquals(next.get("runId"), proof.get("runId"));
        assertEquals(session, proof.get("sessionId").getAsString());
        assertEquals(previous, RunFiles.read(fault.work.resolve("run.json")));
        assertArrayEquals(operation, Files.readAllBytes(fault.operation));
        assertEquals("unknown", RunFiles.read(fault.operation).get("state").getAsString());
    }

    @Test void staleRegistrationBlocksTheNextCheckUntilTheCurrentInstanceIsRegisteredAgain() throws Exception {
        var fault = new Fault("stale", RETAINED, true, false);
        String retained = fault.digest();
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        register(fault);
        JsonObject retiredOwner = RunFiles.read(fault.owner);
        byte[] retirement = Files.readAllBytes(fault.work.resolve("retirement.json"));

        // The machine moved on again after the registration: nothing may start on it.
        fault.rebuild(REBUILT_AGAIN);
        String again = fault.digest();
        var stale = assertThrows(IOException.class, () -> ProductRun.openForStockQualification(fault.leases, fault.machine,
                RunFiles.directory(directory.resolve("stale-check")), null, MANIFEST));
        assertTrue(stale.getMessage().startsWith("BLOCKED: "), stale.getMessage());
        assertTrue(stale.getMessage().contains("changed after its replacement was registered"), stale.getMessage());
        assertEquals(1, fault.starts());
        assertEquals(retiredOwner, RunFiles.read(fault.owner));
        assertArrayEquals(retirement, Files.readAllBytes(fault.work.resolve("retirement.json")));

        // The operator registers the current instance; only the admitted digest moves forward.
        Path refreshed = register(fault);
        JsonObject replacement = RunFiles.read(refreshed).getAsJsonObject("replacement");
        assertEquals(retained, replacement.get("previousManifestSha256").getAsString());
        assertEquals(again, replacement.get("manifestSha256").getAsString());
        var admitted = ProductRun.openForStockQualification(fault.leases, fault.machine,
                RunFiles.directory(directory.resolve("fresh-check")), null, MANIFEST);
        assertTrue(admitted.stockQualificationPending());
        admitted.releaseLease();

        // A machine reverted to the retained instance is that instance again, not a replacement.
        byte[] refreshedBytes = Files.readAllBytes(fault.work.resolve("retirement.json"));
        fault.rebuild(RETAINED);
        var reverted = assertThrows(IOException.class, () -> register(fault));
        assertTrue(reverted.getMessage().contains("the instance the retained session ran on"), reverted.getMessage());
        assertArrayEquals(refreshedBytes, Files.readAllBytes(fault.work.resolve("retirement.json")));
    }

    @Test void aNewSessionOnAnyOtherInstanceThanTheRegisteredOneIsRefused() throws Exception {
        var fault = new Fault("foreign", RETAINED, true, false);
        String retained = fault.digest();
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        String rebuilt = fault.digest();
        register(fault);
        JsonObject retiredOwner = RunFiles.read(fault.owner);
        String[] reports = {null, retained, "5".repeat(64)};
        for (int attempt = 0; attempt < reports.length; attempt++) {
            String reported = reports[attempt];
            fault.voyemu.stopped = false;
            // The manifest at the path is the registered one; only what Voyemu reports for the new session differs.
            fault.voyemu.digest = reported == null ? HostVoyemu.Digest.NONE : HostVoyemu.Digest.FIXED;
            fault.voyemu.fixedDigest = reported;
            var run = ProductRun.openForStockQualification(fault.leases, fault.machine,
                    RunFiles.directory(directory.resolve("foreign-check-" + attempt)), null, MANIFEST,
                    fault.voyemu.client(), "profile");
            var failure = assertThrows(IOException.class, () -> run.start(fault.voyemu.client(), "profile", true, true));
            assertTrue(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
            assertTrue(failure.getMessage().contains(reported == null
                    ? "states no machine manifest digest" : "does not run on the registered replacement instance"), failure.getMessage());
            run.releaseLease();
            assertEquals(retiredOwner, RunFiles.read(fault.owner));
        }
        assertEquals("unknown", RunFiles.read(fault.operation).get("state").getAsString());
    }

    @Test void anActiveOwnerAndALiveSessionBlockRegistration() throws Exception {
        var fault = new Fault("active", RETAINED, true, false);
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        byte[] owner = Files.readAllBytes(fault.owner);
        try (var held = MachineLease.acquire(fault.leases, fault.machine)) {
            var busy = assertThrows(IOException.class,
                    () -> ProductRun.resumeForRetirement(fault.leases, fault.machine, fault.work));
            assertTrue(busy.getMessage().contains("leased by another runner"), busy.getMessage());
        }
        assertFalse(Files.exists(fault.work.resolve("retirement.json")));
        assertArrayEquals(owner, Files.readAllBytes(fault.owner));

        // The guests still run: Voyemu must confirm the stop before anything is registered, and no stop is sent.
        var live = new Fault("live", RETAINED, true, false);
        live.rebuild(REBUILT);
        var running = assertThrows(IOException.class, () -> register(live));
        assertTrue(running.getMessage().contains("retained session is still live"), running.getMessage());
        assertEquals(0, live.stops());
        assertFalse(Files.exists(live.work.resolve("retirement.json")));
    }

    @Test void incompleteEvidenceNeverRegisters() throws Exception {
        var unverified = new Fault("unverified", RETAINED, true, false);
        unverified.voyemu.stopped = true;
        unverified.voyemu.verifiedCleanup = false;
        unverified.rebuild(REBUILT);
        var cleanup = assertThrows(IOException.class, () -> register(unverified));
        assertTrue(cleanup.getMessage().contains("cleanup unverified"), cleanup.getMessage());
        assertFalse(Files.exists(unverified.work.resolve("retirement.json")));

        for (String missing : new String[]{"report", "case", "session", "manifest"}) {
            var fault = new Fault("incomplete-" + missing, RETAINED, true, false);
            fault.voyemu.stopped = true;
            fault.rebuild(REBUILT);
            switch (missing) {
                case "report" -> Files.delete(fault.report);
                case "case" -> fault.writeReport(fault.voyemu.session(), false);
                case "session" -> fault.writeReport("e".repeat(32), true);
                case "manifest" -> {
                    JsonObject report = RunFiles.read(fault.report);
                    report.addProperty("manifest", "b".repeat(64));
                    RunFiles.write(fault.report, report);
                }
                default -> throw new AssertionError(missing);
            }
            var failure = assertThrows(IOException.class, () -> register(fault));
            assertFalse(Files.exists(fault.work.resolve("retirement.json")), missing);
            assertEquals(0, fault.stops(), "the report is checked before Voyemu is asked to confirm a stop: " + missing);
            assertTrue(failure.getMessage().contains(switch (missing) {
                case "report" -> "owning failed installer report";
                case "case" -> "matching failed runtime fault case not found";
                case "session" -> "does not match the retained failed installer lane";
                default -> "does not match the retained failed installer lane";
            }), failure.getMessage());
        }

        // The start receipt of the retained session predates the digest: a rebuilt instance cannot be told apart.
        var undated = new Fault("undated", RETAINED, false, false);
        undated.voyemu.stopped = true;
        undated.rebuild(REBUILT);
        var absent = assertThrows(IOException.class, () -> register(undated));
        assertTrue(absent.getMessage().contains("states no machine manifest digest"), absent.getMessage());
        assertFalse(Files.exists(undated.work.resolve("retirement.json")));
    }

    @Test void anUnknownRebootIsNeverRegisteredAsAReplacement() throws Exception {
        var fault = new Fault("reboot", RETAINED, true, true);
        fault.voyemu.stopped = true;
        fault.rebuild(REBUILT);
        byte[] operation = Files.readAllBytes(fault.operation);
        registering(fault, run -> {
            assertFalse(run.retainsRuntimeFault());
            var stopped = OwnedSession.verifyStoppedForRetirement(fault.voyemu.client(), "profile", fault.machine,
                    fault.work.resolve("session"));
            var failure = assertThrows(IOException.class, () -> run.retireRebuiltRuntime(stopped));
            assertTrue(failure.getMessage().contains("replacement requires the unresolved installer runtime fault"), failure.getMessage());
            return null;
        });
        assertFalse(Files.exists(fault.work.resolve("retirement.json")));
        assertArrayEquals(operation, Files.readAllBytes(fault.operation));
        assertThrows(IOException.class, () -> MachineReadiness.requireQuiescent(fault.leases, fault.machine, "test"));
    }

    @Test void readinessNamesHowTheMachineRelatesToTheRetainedSession() throws Exception {
        var fault = new Fault("diagnosis", RETAINED, true, false);
        String retained = fault.digest();
        assertTrue(blocked(fault).contains(
                "machineInstance: same instance as the retained session (Voyemu manifest " + retained + ")"));
        fault.rebuild(REBUILT);
        assertTrue(blocked(fault).contains("machineInstance: changed since the retained session (Voyemu manifest "
                + retained + " -> " + fault.digest() + ")"));
        Path start = fault.work.resolve("session/start-dispatch.json");
        JsonObject evidence = RunFiles.read(start);
        evidence.getAsJsonObject("response").getAsJsonObject("result").remove("machine_manifest_sha256");
        RunFiles.write(start, evidence);
        assertTrue(blocked(fault).contains("machineInstance: unknown (the retained start receipt states no machine manifest digest)"));
        Files.delete(start);
        assertTrue(blocked(fault).contains("machineInstance: unknown (no readable retained start receipt: "));

        // A readable start receipt beside an unusable manifest names the manifest, not the receipt, as the gap.
        var corrupt = new Fault("corrupt", RETAINED, true, false);
        Files.writeString(corrupt.machine.resolve("runtime.json"), "{not json");
        assertThrows(IOException.class, () -> MachineInstance.current(corrupt.machine));
        assertTrue(blocked(corrupt).contains("machineInstance: unknown (current machine manifest unavailable: "));
        assertTrue(Files.isRegularFile(corrupt.owner));
    }

    /** The guard still blocks; only its diagnosis of the machine instance differs. */
    private static String blocked(Fault fault) {
        var failure = assertThrows(IOException.class,
                () -> MachineReadiness.requireQuiescent(fault.leases, fault.machine, "test"));
        assertTrue(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
        return failure.getMessage();
    }

    @Test void theInstanceIdentityRequiresTheDigestVoyemuReports() {
        assertThrows(IllegalArgumentException.class, () -> new MachineInstance(Path.of("/machine"), "A".repeat(64)));
        assertThrows(IllegalArgumentException.class, () -> new MachineInstance(Path.of("relative"), "a".repeat(64)));
        assertThrows(IllegalArgumentException.class, () -> new MachineInstance(Path.of("/machine"), null));
        assertTrue(MachineInstance.digest("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"));
    }
}
