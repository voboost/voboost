package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.MachineLease;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.VoyemuClient;

class InstallerStockMachineBaselineTest {
    private static final String SERIAL = "emulator-5574";
    private static final String BOOT = "12345678-1234-1234-1234-123456789abc";
    private static final String AFTER = "22345678-1234-1234-1234-123456789abc";
    private static final String SESSION = "a".repeat(32);
    private static final String RELEASE = "1.0.0-beta1";
    private static final String SIGNATURE = "9a".repeat(64);
    private static final String MANIFEST = "d".repeat(64);

    @TempDir Path directory;

    private static JsonObject receipt() throws IOException {
        return RunFiles.parse("""
                {"schemaVersion":1,"serial":"%s","bootId":"%s","releaseIdentity":"%s",
                 "candidateSignature":"%s","kind":"qnx-stock-observation","qnx":"absent","enforcing":true}
                """.formatted(SERIAL, BOOT, RELEASE, SIGNATURE));
    }

    @Test void bindsQnxAbsenceToTheExactCandidateAndOwnedAndroidBoot() throws Exception {
        var receipt = receipt();
        assertDoesNotThrow(() -> InstallerDriver.requireQnxStockReceipt(receipt, SERIAL, BOOT, RELEASE, SIGNATURE));
        assertThrows(IOException.class, () -> InstallerDriver.requireQnxStockReceipt(receipt,
                "emulator-5588", BOOT, RELEASE, SIGNATURE));
        assertThrows(IOException.class, () -> InstallerDriver.requireQnxStockReceipt(receipt,
                SERIAL, "22345678-1234-1234-1234-123456789abc", RELEASE, SIGNATURE));
        assertThrows(IOException.class, () -> InstallerDriver.requireQnxStockReceipt(receipt,
                SERIAL, BOOT, RELEASE, "9b".repeat(64)));
    }

    @Test void rejectsUnknownQnxStateAndNonEnforcingOrExtendedReceipts() throws Exception {
        var unknown = receipt();
        unknown.addProperty("qnx", "unknown");
        var permissive = receipt();
        permissive.addProperty("enforcing", false);
        var extended = receipt();
        extended.addProperty("other", true);
        for (JsonObject rejected : new JsonObject[]{unknown, permissive, extended}) {
            assertThrows(IOException.class,
                    () -> InstallerDriver.requireQnxStockReceipt(rejected, SERIAL, BOOT, RELEASE, SIGNATURE));
        }
    }

    @Test void missingPolicyTriggersOneDurableWarmRebootAndPreservesFreshProofs() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.WITNESSED)) {
            Path output = fixture.driver.verifyStockMachineBaseline(fixture.publicRoot);
            JsonObject proof = RunFiles.read(output);
            assertEquals(1, fixture.reboots());
            assertEquals("verified", fixture.operationState());
            assertEquals(AFTER, proof.getAsJsonObject("observedBoots").get("android").getAsString());
            for (String field : List.of("stockMachineBefore", "stockMachineAfter", "androidPolicyReboot", "androidPolicyRebootQnx",
                    "androidAbsence", "androidBootBefore", "androidBootAfter", "qnxAbsence")) {
                assertTrue(Files.isRegularFile(Path.of(proof.get(field).getAsString())), field);
            }
            assertEquals(AFTER, RunFiles.read(Path.of(proof.get("qnxAbsence").getAsString()))
                    .get("bootId").getAsString());
        }
    }

    @Test void staleArmCannotDispatchAnyReboot() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.STALE_ARM)) {
            assertThrows(IOException.class, () -> fixture.driver.verifyStockMachineBaseline(fixture.publicRoot));
            assertEquals(0, fixture.reboots());
            assertEquals("not-dispatched", fixture.operationState());
            assertNull(fixture.run.pending());
        }
    }

    @Test void successfulRebootIsJournaledEvenWhenThePolicyWitnessFails() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.FAILED_WITNESS)) {
            assertThrows(IOException.class, () -> fixture.driver.verifyStockMachineBaseline(fixture.publicRoot));
            assertEquals(1, fixture.reboots());
            assertEquals("verified", fixture.operationState());
            assertNull(fixture.run.pending());
            assertFalse(fixture.qnxRead());
        }
    }

    @Test void duplicateArmAndStaleWitnessBracketCannotReplayARebootOrAcceptStock() throws Exception {
        for (Scenario scenario : List.of(Scenario.DUPLICATE_ARM, Scenario.STALE_BRACKET)) {
            try (Fixture fixture = new Fixture(scenario, Files.createDirectory(directory.resolve(scenario.name())))) {
                assertThrows(IOException.class, () -> fixture.driver.verifyStockMachineBaseline(fixture.publicRoot));
                assertEquals(1, fixture.reboots());
                assertEquals("verified", fixture.operationState());
                assertFalse(fixture.qnxRead());
            }
        }
    }

    @Test void changedQnxIncarnationRetainsTheDispatchedOperationAndSkipsAcceptance() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.QNX_CHANGED)) {
            assertThrows(IOException.class, () -> fixture.driver.verifyStockMachineBaseline(fixture.publicRoot));
            assertEquals(1, fixture.reboots());
            assertEquals("unknown", fixture.operationState());
            assertFalse(fixture.qnxRead());
        }
    }

    @Test void duplicateKeysInOriginalQnxStdoutCannotAuthorizeStock() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.DUPLICATE_QNX)) {
            assertThrows(IOException.class, () -> fixture.driver.verifyStockMachineBaseline(fixture.publicRoot));
            assertEquals(0, fixture.reboots());
            assertTrue(fixture.qnxRead());
        }
    }

    @Test void causalLogsUseTheOwnerRouteWhileSupportLogsUseThePackagedInstaller() throws Exception {
        try (var fixture = new Fixture(Scenario.WITNESSED)) {
            assertThrows(IOException.class, fixture.driver::measureVehicleStartup);
            assertFalse(Files.exists(directory.resolve("diagnostic-log-request")));
            var requested = RunFiles.read(directory.resolve("owner-log-request.json"));
            assertEquals("owner-log-export", requested.get("action").getAsString());
            assertEquals(BOOT, requested.get("bootId").getAsString());
            assertTrue(requested.get("directory").getAsString().matches("logs-[1-9][0-9]*"));

            fixture.driver.captureDiagnosticLogs("support");
            assertTrue(Files.exists(directory.resolve("diagnostic-log-request")));
        }
    }

    @Test void admitsTheSameSessionOnlyAfterBothStockProofs() throws Exception {
        try (var fixture = new Fixture(Scenario.WITNESSED, directory, true)) {
            var retired = Files.readAllBytes(fixture.owner);
            var oldReport = Files.readAllBytes(fixture.oldReport);
            assertThrows(IOException.class, () -> fixture.run.reserve(ProductRun.Kind.INSTALL, receipt()));
            assertThrows(IOException.class, fixture.run::requireTestReady);
            assertThrows(IOException.class, fixture.run::handoff);
            assertArrayEquals(retired, Files.readAllBytes(fixture.owner));

            Path evidence = fixture.driver.qualifyStockMachine(fixture.publicRoot);
            assertEquals(SESSION, RunFiles.read(evidence).get("sessionId").getAsString());
            assertTrue(fixture.qnxRead());
            assertEquals(1, fixture.reboots());
            assertEquals(fixture.run.identity(), RunFiles.read(fixture.owner));
            assertArrayEquals(oldReport, Files.readAllBytes(fixture.oldReport));
            assertDoesNotThrow(fixture.run::requireTestReady);
            try (var unstarted = fixture.run.reserve(ProductRun.Kind.INSTALL, receipt())) {
                assertEquals(ProductRun.Kind.INSTALL, unstarted.kind());
            }
        }
    }

    @Test void replacementRequiresThePendingPackageToBeAbsentInTheQualifiedBoot() throws Exception {
        try (var fixture = new Fixture(Scenario.REPLACEMENT_FIXTURE, directory, true)) {
            byte[] retired = Files.readAllBytes(fixture.owner);
            var failure = assertThrows(IOException.class, () -> fixture.driver.qualifyStockMachine(fixture.publicRoot));
            assertTrue(failure.getMessage().contains("replaced test fixture must be absent"));
            assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
        }
    }

    @Test void replacementPublishesOwnershipWithThePackageAbsenceProof() throws Exception {
        try (var fixture = new Fixture(Scenario.REPLACEMENT_ABSENT, directory, true)) {
            Path proof = fixture.driver.qualifyStockMachine(fixture.publicRoot);
            assertEquals("ru.voboost.tests.launcherfixture", RunFiles.read(proof).get("absentTestFixture").getAsString());
            assertEquals(fixture.run.identity(), RunFiles.read(fixture.owner));
        }
    }

    @Test void failedStockProofNeverTransfersOwnershipAndAllowsAStoppedAttemptToBeReplaced()
            throws Exception {
        Fixture fixture = new Fixture(Scenario.DUPLICATE_QNX, directory, true);
        byte[] retired = Files.readAllBytes(fixture.owner);
        try (fixture) {
            assertThrows(IOException.class, () -> fixture.driver.qualifyStockMachine(fixture.publicRoot));
            assertThrows(IOException.class, () -> fixture.run.reserve(ProductRun.Kind.INSTALL, receipt()));
            assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
        }
        Path leases = directory.resolve("leases");
        Path retry = directory.resolve("retry");
        assertThrows(IOException.class, () -> ProductRun.openForStockQualification(
                leases, fixture.machine, directory.resolve("another-candidate"), null, "1".repeat(64)));
        try (var attempt = ProductRun.openForStockQualification(leases, fixture.machine, retry, null, MANIFEST)) {
            assertTrue(attempt.stockQualificationPending());
        }
        assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
    }

    @Test void interruptedQualificationKeepsItsExistingAttemptAndBlocksASecondStart() throws Exception {
        try (var fixture = new Fixture(Scenario.WITNESSED, directory, true)) {
            byte[] retired = Files.readAllBytes(fixture.owner);
            fixture.run.releaseLease();
            var rejected = assertThrows(IOException.class, () -> ProductRun.openForStockQualification(
                    directory.resolve("leases"), fixture.machine, directory.resolve("retry"), null, MANIFEST));
            assertTrue(rejected.getMessage().contains(fixture.work.toString()));
            assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
        }
    }

    @Test void lookupRecoversTheOwnedQualificationWithoutReplayingItsStart() throws Exception {
        try (var fixture = new Fixture(Scenario.WITNESSED, directory, true)) {
            byte[] retired = Files.readAllBytes(fixture.owner);
            fixture.run.releaseLease();
            try (var retry = ProductRun.openForStockQualification(directory.resolve("leases"), fixture.machine,
                    directory.resolve("retry"), null, MANIFEST, fixture.client, "profile")) {
                assertTrue(retry.stockQualificationPending());
                assertEquals(1, fixture.requests.stream().filter("session.start"::equals).count());
                assertEquals(1, fixture.requests.stream().filter("session.stop"::equals).count());
                assertEquals(1, fixture.requests.stream().filter("operation.get"::equals).count());
                assertEquals("complete", RunFiles.read(fixture.work.resolve("run.json")).get("state").getAsString());
                assertTrue(Files.isRegularFile(fixture.work.resolve("stock-qualification-cleanup.json")));
                assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
            }
        }
    }

    @Test void aRejectedRecoveryStopKeepsTheAttemptAndDoesNotGainAnOwner() throws Exception {
        try (var fixture = new Fixture(Scenario.STOP_REJECTED, directory, true)) {
            byte[] retired = Files.readAllBytes(fixture.owner);
            fixture.run.releaseLease();
            assertThrows(IOException.class, () -> ProductRun.openForStockQualification(directory.resolve("leases"),
                    fixture.machine, directory.resolve("retry"), null, MANIFEST, fixture.client, "profile"));
            assertEquals(1, fixture.requests.stream().filter("session.start"::equals).count());
            assertEquals(1, fixture.requests.stream().filter("session.stop"::equals).count());
            assertFalse(Files.exists(fixture.work.resolve("stock-qualification-cleanup.json")));
            assertEquals("ready", RunFiles.read(fixture.work.resolve("run.json")).get("state").getAsString());
            assertArrayEquals(retired, Files.readAllBytes(fixture.owner));
        }
    }

    @Test void foreignRetirementDoesNotAcceptAnObservationAttempt() throws Exception {
        var machine = Files.createDirectory(directory.resolve("machine")).toRealPath();
        Path owner = retiredOwner(directory, machine);
        Path retirement = directory.resolve("old-run/retirement.json");
        var proof = RunFiles.read(retirement);
        proof.addProperty("machine", directory.resolve("foreign").toString());
        RunFiles.write(retirement, proof);
        assertThrows(IOException.class, () -> ProductRun.openForStockQualification(
                directory.resolve("leases"), machine, directory.resolve("new"), null, MANIFEST));
        assertEquals("retired-failed", RunFiles.read(owner).get("state").getAsString());
    }

    private static Path retiredOwner(Path directory, Path machine) throws IOException {
        return retiredOwner(directory, machine, false);
    }

    private static Path retiredOwner(Path directory, Path machine, boolean replaced) throws IOException {
        Path old = RunFiles.directory(directory.resolve("old-run"));
        var record = RunFiles.parse("""
                {"schemaVersion":1,"runId":"88888888-8888-8888-8888-888888888888","state":"retired-failed"}
                """);
        record.addProperty("machine", machine.toString());
        record.addProperty("work", old.toString());
        RunFiles.write(old.resolve("run.json"), record);
        RunFiles.write(old.resolve("report.json"), RunFiles.parse("{\"status\":\"failed\"}"));
        var retirement = RunFiles.parse("""
                {"schemaVersion":1,"disposition":"retired-failed","acceptance":"FAILED","operationResolution":"retained",
                 "baselineRequired":true,"stop":{"session_id":"cccccccccccccccccccccccccccccccc","accepted":true,
                  "cleanup":{"verified":true,"supervisor_endpoint_closed":true,"supervisor_lock_released":true}}}
                """);
        retirement.add("machine", record.get("machine"));
        retirement.add("runId", record.get("runId"));
        if (replaced) {
            retirement.remove("stop");
            retirement.add("replacement", RunFiles.parse("""
                    {"previousSessionId":"cccccccccccccccccccccccccccccccc","package":"ru.voboost.tests.launcherfixture"}
                    """));
        }
        RunFiles.write(old.resolve("retirement.json"), retirement);
        try (var lease = MachineLease.acquire(directory.resolve("leases"), machine)) {
            Path owner = lease.directory().resolve("owner.json");
            RunFiles.write(owner, record);
            return owner;
        }
    }

    @Test void rootAbsenceRequiresOneStrictOriginalStdoutRecord() throws Exception {
        try (Fixture fixture = new Fixture(Scenario.WITNESSED)) {
            Path stdout = directory.resolve("root-observation");
            String ready = """
                    {"schema":2,"source":"voboost","status":"ready","boot_id":"%s","data":{"root":"absent"}}
                    """.formatted(BOOT);
            for (String invalid : List.of(ready + ready,
                    ready.replace("\"root\":\"absent\"", "\"root\":\"present\",\"root\":\"absent\""))) {
                Files.writeString(stdout, invalid);
                assertThrows(IOException.class, () -> fixture.driver.observeAbsentAndroidRoot(BOOT));
            }
            Files.writeString(stdout, ready);
            assertTrue(Files.isRegularFile(fixture.driver.observeAbsentAndroidRoot(BOOT)));
        }
    }

    private enum Scenario {
        WITNESSED, STALE_ARM, FAILED_WITNESS, QNX_CHANGED, DUPLICATE_QNX, DUPLICATE_ARM, STALE_BRACKET, STOP_REJECTED,
        REPLACEMENT_FIXTURE, REPLACEMENT_ABSENT
    }

    private final class Fixture implements AutoCloseable {
        final Path machine, work, rebooted, qnxRead, publicRoot;
        final List<String> requests = new ArrayList<>();
        final ProductRun run;
        final InstallerDriver driver;

        Fixture(Scenario scenario) throws Exception { this(scenario, directory); }

        private final Path owner, oldReport;
        private final VoyemuClient client;

        Fixture(Scenario scenario, Path directory) throws Exception {
            this(scenario, directory, false);
        }

        Fixture(Scenario scenario, Path directory, boolean retired) throws Exception {
            machine = Files.createDirectory(directory.resolve("machine")).toRealPath();
            work = RunFiles.directory(directory.resolve("run"));
            rebooted = directory.resolve("rebooted");
            qnxRead = directory.resolve("qnx-read");
            publicRoot = Files.write(directory.resolve("public-root"), new byte[32]);
            Files.writeString(machine.resolve("runtime.json"), """
                    {"kind":"portable-guest-runtime","profile":"profile","qnx":{}}
                    """);
            Path contents = Files.createDirectories(directory.resolve("Mounted.app/Contents/Resources")).getParent();
            Files.write(contents.resolve("Resources/voboost.json.sig"), java.util.HexFormat.of().parseHex(SIGNATURE));
            Path candidate = Files.writeString(Files.createDirectory(contents.resolve("MacOS")).resolve("installer"), """
                    #!/bin/sh
                    if test "$1" = --logs; then
                      : > "$(dirname -- "$0")/../../../diagnostic-log-request"
                      exit 7
                    fi
                    test "$1" = --observe || exit 2
                    cat "$(dirname -- "$0")/../../../root-observation"
                    """);
            assertTrue(candidate.toFile().setExecutable(true));
            var observer = Files.readString(Path.of("release/fixtures/wire/uninstall-absence.json"));
            observer = observer.replace("fedcba98-7654-3210-fedc-ba9876543210", BOOT);
            boolean duplicateQnx = scenario == Scenario.DUPLICATE_QNX;
            String direct = duplicateQnx ? observer : observer.replace("\"name\":\"policy\",\"absent\":true",
                    "\"name\":\"policy\",\"absent\":false");
            Files.writeString(directory.resolve("direct"), envelope(direct) + "\n");
            Files.writeString(directory.resolve("boot-before"), boot(BOOT) + "\n");
            Files.writeString(directory.resolve("boot-after"), boot(AFTER) + "\n");
            JsonObject witnessed = envelope(observer.replace(BOOT, AFTER));
            witnessed.add("beforeBoot", boot(scenario == Scenario.STALE_BRACKET ? BOOT : AFTER));
            witnessed.add("afterBoot", boot(AFTER));
            Files.writeString(directory.resolve("witnessed"), witnessed + "\n");
            JsonObject qnx = receipt();
            if (!duplicateQnx) qnx.addProperty("bootId", AFTER);
            String qnxStdout = qnx + "\n";
            if (duplicateQnx) qnxStdout = qnxStdout.replace("\"enforcing\":true", "\"enforcing\":false,\"enforcing\":true");
            Files.writeString(directory.resolve("qnx"), qnxStdout);
            String armed = "printf '%s\\n' 'android-stock-policy-witness-armed-v1 bootId="
                    + (scenario == Scenario.STALE_ARM ? AFTER : BOOT) + "' >&2";
            String witnessResult = switch (scenario) {
                case FAILED_WITNESS -> "exit 7";
                case DUPLICATE_ARM -> armed + "; cat witnessed";
                default -> "cat witnessed";
            };
            Path executable = Files.writeString(directory.resolve("emulator-driver"), """
                    #!/bin/sh
                    cd -- "$(dirname -- "$0")" || exit 1
                    case "$(cat "$2")" in
                      *'"action":"boot-observation"'*)
                        if test -e rebooted; then cat boot-after; else cat boot-before; fi ;;
                      *'"action":"android-stock"'*) cat direct ;;
                      *'"action":"android-stock-after-reboot"'*)
                        %s
                        attempt=0
                        while ! test -e rebooted && test "$attempt" -lt 100; do
                          sleep .03
                          attempt=$((attempt + 1))
                        done
                        test -e rebooted || exit 6
                        %s ;;
                      *'"action":"qnx-stock"'*) : > qnx-read; cat qnx ;;
                      *'"action":"fixture-state"'*) cat fixture-state ;;
                      *'"action":"owner-log-export"'*) cp "$2" owner-log-request.json; exit 7 ;;
                      *) exit 9 ;;
                    esac
                    """.formatted(armed, witnessResult));
            assertTrue(executable.toFile().setExecutable(true));

            var retained = new java.util.HashMap<String, JsonObject>();
            client = new VoyemuClient((data, timeout) -> {
                JsonObject request = RunFiles.parse(data);
                String name = request.get("op").getAsString();
                requests.add(name);
                JsonObject response = switch (name) {
                    case "info" -> RunFiles.parse("{\"api\":\"voyemu.test\",\"schema\":1}");
                    case "profile.get" -> RunFiles.parse("{\"id\":\"profile\"}");
                    case "session.start" -> {
                        var started = RunFiles.parse("""
                                {"profile":"profile","background":true,"session":{"id":"%s","ownership_id":"%s"}}
                                """.formatted(SESSION, "b".repeat(32)));
                        started.addProperty("machine_seed", machine.toString());
                        yield started;
                    }
                    case "session.status" -> status(scenario);
                    case "operation.get" -> {
                        String target = request.getAsJsonObject("target").get("request_id").getAsString();
                        JsonObject original = retained.get(target);
                        var record = RunFiles.parse("""
                                {"status":"terminal","outcome":"completed","operation_id":"%s",
                                 "request_id":"%s","profile":"profile","ownership_id":"%s",
                                 "op":"session.start","scope":"profile:profile"}
                                """.formatted("c".repeat(32), target, "b".repeat(32)));
                        record.add("owned_session_observed",
                                original.getAsJsonObject("result").getAsJsonObject("session"));
                        record.add("response", original);
                        yield record;
                    }
                    case "session.wait" -> {
                        assertEquals("android.ready", request.get("predicate").getAsString());
                        JsonObject ready = RunFiles.parse("{\"predicate\":\"android.ready\",\"ready\":true}");
                        ready.add("last_observation", status(scenario));
                        yield ready;
                    }
                    case "multimedia.reboot" -> {
                        assertEquals("warm", request.get("mode").getAsString());
                        assertEquals("dispatched", operationState());
                        Files.createFile(rebooted);
                        yield RunFiles.parse("""
                                {"session_id":"%s","status":"completed","scope":"guest_boot_changed","boot_id_before":"%s",
                                 "boot_id":"%s","android_pid_before":42,"android_pid":42}
                                """.formatted(SESSION, BOOT, AFTER));
                    }
                    case "session.stop" -> scenario == Scenario.STOP_REJECTED ? null : RunFiles.parse("""
                            {"session_id":"%s","accepted":true,"cleanup":{"verified":true,
                             "supervisor_endpoint_closed":true,"supervisor_lock_released":true}}
                            """.formatted(SESSION));
                    default -> throw new AssertionError(request);
                };
                JsonObject wire = RunFiles.parse("{\"schema\":1,\"ok\":true,\"elapsed_ms\":0}");
                wire.add("request_id", request.get("request_id"));
                wire.addProperty("operation_id", "c".repeat(32));
                if (response == null) {
                    wire.addProperty("ok", false);
                    wire.add("error", RunFiles.parse("""
                            {"code":"SESSION_CLEANUP_FAILED","message":"stop rejected before execution",
                             "outcome":"not_started","retryable":false}
                            """));
                } else {
                    wire.add("result", response);
                }
                if ("session.start".equals(name)) retained.put(request.get("request_id").getAsString(), wire);
                return new VoyemuClient.ProcessResult(0, false, wire.toString(), "");
            });
            boolean replaced = scenario == Scenario.REPLACEMENT_FIXTURE || scenario == Scenario.REPLACEMENT_ABSENT;
            owner = retired ? retiredOwner(directory, machine, replaced) : null;
            if (replaced) {
                var state = new JsonObject();
                state.addProperty("schemaVersion", 1);
                state.addProperty("serial", SERIAL);
                state.addProperty("body", "fixture-state-v1\nbootId=" + AFTER
                        + "\npackage=ru.voboost.tests.launcherfixture\nstate="
                        + (scenario == Scenario.REPLACEMENT_FIXTURE ? "present\n" : "absent\n"));
                RunFiles.write(directory.resolve("fixture-state"), state);
            }
            oldReport = directory.resolve("old-run/report.json");
            run = retired
                    ? ProductRun.openForStockQualification(directory.resolve("leases"), machine, work, null, MANIFEST)
                    : ProductRun.open(directory.resolve("leases"), machine, work);
            OwnedSession session = run.start(client, "profile", true, true);
            driver = new InstallerDriver(candidate, RunFiles.directory(work.resolve("driver")), client, session,
                    "profile", MANIFEST, RELEASE, "e".repeat(64), run, null);
            driver.configureEmulatorDriver(executable);
        }

        private JsonObject status(Scenario scenario) throws IOException {
            boolean after = Files.exists(rebooted);
            JsonObject status = RunFiles.parse("""
                    {"ok":true,"stopped":false,"session_id":"%s","android_pid":42,"qnx_pid":43,
                    "deliveries":{"android":{"pid":42,"serial":"%s","reboot":{"status":"completed","boot_id":"%s"}},
                     "qnx":{"pid":43,"generation":"%s","vehicle":{"status":"guest_acknowledged"}}}}
                    """.formatted(SESSION, SERIAL, after ? AFTER : BOOT, after && scenario == Scenario.QNX_CHANGED ? "2" : "1"));
            status.addProperty("machine_seed", machine.toString());
            return status;
        }

        long reboots() { return requests.stream().filter("multimedia.reboot"::equals).count(); }
        boolean qnxRead() { return Files.exists(qnxRead); }
        String operationState() throws IOException {
            return RunFiles.read(work.resolve("operations/000001/operation.json")).get("state").getAsString();
        }

        @Override public void close() throws Exception {
            if (run.pending() == null) run.close();
            else run.releaseLease();
        }
    }

    private static JsonObject boot(String bootId) {
        return envelope("bootCompleted=1\nbootId=" + bootId + "\nenforcing=Enforcing\noperation:\n");
    }

    private static JsonObject envelope(String body) {
        JsonObject response = new JsonObject();
        response.addProperty("schemaVersion", 1);
        response.addProperty("serial", SERIAL);
        response.addProperty("body", body);
        return response;
    }
}

