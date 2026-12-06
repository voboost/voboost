package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ru.voboost.tests.RunFiles;

class InstallerDriverTest {
    @Test void normalUninstallCanFinishThePackagedInstallerReconnectWindow() {
        assertTrue(InstallerDriver.NORMAL_UNINSTALL_SCOPE.compareTo(java.time.Duration.ofMinutes(15)) > 0);
    }

    private enum WindowDiagnostic { SAME_BOOT, OTHER_BOOT, INTERRUPTED }

    @ParameterizedTest
    @EnumSource(WindowDiagnostic.class)
    void rejectedForcedEvDrawerReadKeepsOnlyCurrentBootDiagnostics(WindowDiagnostic diagnostic, @TempDir Path directory) throws Exception {
        String profile = "profile", sessionId = "a".repeat(32), owner = "b".repeat(32);
        String boot = "12345678-1234-1234-1234-123456789abc";
        String otherBoot = "22345678-1234-1234-1234-123456789abc";
        String diagnosticBoot = diagnostic == WindowDiagnostic.OTHER_BOOT ? otherBoot : boot;
        var cancelled = new InterruptedException("diagnostic screenshot cancelled");
        Path machine = Files.createDirectory(directory.resolve("machine")).toRealPath();
        Files.writeString(machine.resolve("runtime.json"),
                "{\"kind\":\"portable-guest-runtime\",\"profile\":\"profile\"}");
        Path artifacts = Files.createDirectories(directory.resolve(".local/build/tmp"));
        Files.createDirectory(directory.resolve("machines"));
        var observations = new java.util.ArrayList<String>();
        var client = new ru.voboost.voyemu.VoyemuClient((request, timeout) -> {
            JsonObject call = json(request);
            String operation = call.get("op").getAsString();
            JsonObject reply = new JsonObject();
            reply.addProperty("schema", 1);
            reply.add("request_id", call.get("request_id"));
            reply.addProperty("operation_id", "c".repeat(32));
            reply.addProperty("elapsed_ms", 0);
            reply.addProperty("ok", true);
            JsonObject result = switch (operation) {
                case "info" -> json("{\"api\":\"voyemu.test\",\"schema\":1}");
                case "profile.get" -> json("{\"id\":\"profile\"}");
                case "session.start" -> {
                    var started = json("{\"profile\":\"profile\",\"background\":true,\"session\":{\"id\":\"%s\",\"ownership_id\":\"%s\"}}"
                            .formatted(sessionId, owner));
                    started.addProperty("machine_seed", machine.toString());
                    yield started;
                }
                case "session.status" -> json("""
                        {"session_id":"%s","ok":true,"stopped":false,"android_pid":100,"qnx_pid":200,
                         "deliveries":{"android":{"serial":"emulator-5554","pid":100},"qnx":{"pid":200}}}
                        """.formatted(sessionId));
                case "session.ui" -> {
                    observations.add(operation);
                    yield json("""
                            {"format":"voyemu.session.ui.v1","profile":"%s","session_id":"%s",
                             "atomic_ui_state":false,"cluster":null,"multimedia":[
                              {"screen":"primary","status":"unavailable","complete":false,"nodes":[],"windows":[],
                               "error_code":"TREE_REJECTED","error":{"code":"TREE_REJECTED","outcome":"not_started",
                               "retryable":false,"message":"TREE_REJECTED: guest could not verify current UI tree; reason=application_window_unverified; error_type=IllegalStateException"}},null]}
                            """.formatted(profile, sessionId));
                }
                case "session.screenshot" -> {
                    observations.add(operation);
                    if (diagnostic == WindowDiagnostic.INTERRUPTED) throw cancelled;
                    Path source = Path.of(call.get("artifact_dir").getAsString());
                    assertEquals(artifacts, source.getParent());
                    Files.createDirectory(source);
                    assertTrue(javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1920, 720,
                            java.awt.image.BufferedImage.TYPE_INT_RGB), "png", source.resolve("primary.png").toFile()));
                    var capture = json("""
                            {"schema":1,"session_id":"%s","android_boot_id":"%s","android_pid":100,
                             "accepted":true,"android_boot_identity_verified":true,"android_frames_verified":true,
                             "frames":[{"screen":"primary","source":"android_sdk","file":"primary.png","derived":false,
                                        "width":1920,"height":720,
                                        "freshness":{"within_limit":true},
                                        "host_interval":{"clock_domain":"host.steady","start_ns":"100","end_ns":"200"}}]}
                            """.formatted(sessionId, diagnosticBoot));
                    capture.addProperty("artifact_dir", source.toString());
                    yield capture;
                }
                case "session.logs" -> {
                    observations.add(operation);
                    assertEquals("incidents", call.get("source").getAsString());
                    yield json("""
                            {"source":"incidents","system":"multimedia","status":"ready","boot":{"id":"%s"},
                             "cursor":{"session_id":"%s","system":"multimedia","stream_id":"sample","after_seq":"2"},
                             "has_more":false,"cursor_reset":false,"sources":{"logcat_events":{"status":"ready"}},
                             "entries":[{"type":"incident","incident":{"id":"sample:1","kind":"am_crash","revision":1,
                              "boot_id":"%s","process":{"name":"com.qinggan.usersettingtracking","pid":123}}},
                             {"type":"incident","incident":{"id":"sample:2","kind":"am_crash","revision":1,
                              "boot_id":"%s","process":{"name":"com.qinggan.old","pid":124}}}]}
                            """.formatted(diagnosticBoot, sessionId, boot, otherBoot));
                }
                case "session.stop" -> json("""
                        {"session_id":"%s","accepted":true,"cleanup":{"verified":true,
                         "supervisor_endpoint_closed":true,"supervisor_lock_released":true}}
                        """.formatted(sessionId));
                default -> throw new AssertionError("Unexpected emulator request: " + operation);
            };
            reply.add("result", result);
            return new ru.voboost.voyemu.VoyemuClient.ProcessResult(0, false, reply.toString(), "");
        });
        Path runDirectory = ru.voboost.tests.RunFiles.directory(directory.resolve("run"));
        Path driver = directory.resolve("driver");
        Files.writeString(driver, """
                #!/bin/sh
                test "$1" = --emulator-check || exit 2
                /usr/bin/grep -q boot-observation "$2" || exit 2
                cat <<'JSON'
                {"schemaVersion":1,"serial":"emulator-5554","body":"bootCompleted=1\\nbootId=12345678-1234-1234-1234-123456789abc\\nenforcing=Enforcing\\noperation:\\n"}
                JSON
                """);
        assertTrue(driver.toFile().setExecutable(true));
        try (var run = ru.voboost.tests.ProductRun.open(directory.resolve("locks"), machine, runDirectory)) {
            var owned = ru.voboost.voyemu.OwnedSession.start(client, profile, machine,
                    ru.voboost.tests.RunFiles.directory(runDirectory.resolve("session")), false);
            run.attach(owned);
            Path evidence = ru.voboost.tests.RunFiles.directory(runDirectory.resolve("driver"));
            var installer = new InstallerDriver(driver, evidence,
                    client, owned, profile, "manifest", "version", "catalog", run, driver, false);
            installer.configureEmulatorDriver(driver);
            try {
                var unavailable = assertThrows(ru.voboost.voyemu.SessionUi.Unavailable.class, installer::fevObserve);
                assertTrue(unavailable.getMessage().contains("application_window_unverified"), unavailable::getMessage);
                if (diagnostic == WindowDiagnostic.INTERRUPTED) {
                    assertTrue(Thread.currentThread().isInterrupted());
                    assertArrayEquals(new Throwable[] {cancelled}, unavailable.getSuppressed());
                }
            } finally {
                if (diagnostic == WindowDiagnostic.INTERRUPTED) Thread.interrupted();
            }
            assertThrows(ru.voboost.voyemu.SessionUi.Unavailable.class, installer::fevObserve);
            assertNull(run.pending(), "A rejected observation never dispatches a product mutation");
            assertDoesNotThrow(run::requireTestReady);
            Path receipt = evidence.resolve("first-unverified-window.json");
            if (diagnostic == WindowDiagnostic.INTERRUPTED) {
                assertEquals(List.of("session.ui", "session.screenshot", "session.ui"), observations);
                assertFalse(Files.exists(receipt));
                return;
            }
            assertEquals(List.of("session.ui", "session.screenshot", "session.logs", "session.ui"), observations);
            var proof = ru.voboost.tests.RunFiles.read(receipt);
            assertEquals(boot, proof.get("expectedBootId").getAsString());
            assertEquals(sessionId, proof.get("sessionId").getAsString());
            var incidents = proof.getAsJsonObject("crashes").getAsJsonArray("incidents");
            if (diagnostic == WindowDiagnostic.SAME_BOOT) {
                assertEquals(1, incidents.size());
                assertEquals("com.qinggan.usersettingtracking", incidents.get(0).getAsJsonObject().get("process").getAsString());
                assertTrue(Files.isRegularFile(Path.of(proof.get("screenshot").getAsString())));
                assertTrue(proof.has("screenshotReceipt"), "The PNG must link to its original Voyemu capture receipt");
                var captured = ru.voboost.tests.RunFiles.read(Path.of(proof.get("screenshotReceipt").getAsString()))
                        .getAsJsonObject("response").getAsJsonObject("result");
                assertEquals(boot, captured.get("android_boot_id").getAsString());
                var frame = captured.getAsJsonArray("frames").get(0).getAsJsonObject();
                assertEquals("100", frame.getAsJsonObject("host_interval").get("start_ns").getAsString());
            } else {
                assertTrue(incidents.isEmpty());
                assertFalse(proof.has("screenshot"));
                assertFalse(proof.has("screenshotReceipt"));
                assertTrue(proof.has("crashError"));
                assertTrue(proof.has("screenshotError"));
                assertFalse(Files.exists(evidence.resolve("first-unverified-window.png")));
            }
            try (var temporary = Files.list(artifacts)) {
                assertTrue(temporary.findAny().isEmpty());
            }
            assertTrue(Files.isRegularFile(Path.of(proof.get("uiRejection").getAsString())));
        }
    }

    private static InstallerDriver.BootData captureBoot(String id, boolean ready, boolean enforcing) {
        return new InstallerDriver.BootData(id, ready, enforcing, new JsonObject(), null);
    }

    @Test void freshInstallNeverDispatchesOnInstalledOrPreviousBootEvidence() throws Exception {
        String boot = "12345678-1234-1234-1234-123456789abc";
        JsonObject absent = json("""
                {"schema":2,"source":"voboost","status":"ready","boot_id":"%s","data":{"root":"absent"}}
                """.formatted(boot));
        JsonObject installed = absent.deepCopy();
        installed.getAsJsonObject("data").addProperty("root", "present");
        JsonObject stale = absent.deepCopy();
        stale.addProperty("boot_id", "22345678-1234-1234-1234-123456789abc");
        JsonObject withoutBoot = absent.deepCopy();
        withoutBoot.remove("boot_id");
        for (JsonObject invalid : List.of(installed, stale, withoutBoot)) {
            var failure = assertThrows(IOException.class, () -> InstallerDriver.requireRootAbsence(invalid, boot));
            assertTrue(failure.getMessage().contains("root absence"));
        }
        assertDoesNotThrow(() -> InstallerDriver.requireRootAbsence(absent, boot));
    }

    @Test void launcherWarmupWaitsForVisibleNodesInTheCompleteMainWindow() throws Exception {
        JsonObject ui = json("""
                {"screens":[{"screen":"primary","status":"partial","windows":[
                  {"id":"home","package":"com.qinggan.app.launcher",
                   "title":"com.qinggan.app.launcher/com.qinggan.app.launcher.activity.MainActivity",
                   "read_complete":false},
                  {"id":"nav","package":"com.qinggan.app.launcher","title":"MainScreenNavigationBar","read_complete":true},
                  {"id":"crash","package":"android","title":"Application Error: com.qinggan.app.messagecenter","read_complete":true}
                ],"nodes":[
                  {"window_id":"nav","package":"com.qinggan.app.launcher","present":true,"visible":true}
                ]}]}
                """);
        var screen = ui.getAsJsonArray("screens").get(0).getAsJsonObject();
        var main = screen.getAsJsonArray("windows").get(0).getAsJsonObject();
        var nodes = screen.getAsJsonArray("nodes");
        assertFalse(InstallerDriver.launcherHomeVisible(ui));

        // An independent window is opaque even once its package has another visible surface.
        var homeNode = nodes.get(0).getAsJsonObject().deepCopy();
        homeNode.addProperty("window_id", "home");
        nodes.add(homeNode);
        assertFalse(InstallerDriver.launcherHomeVisible(ui));
        main.addProperty("read_complete", true);
        homeNode.addProperty("visible", false);
        assertFalse(InstallerDriver.launcherHomeVisible(ui));
        homeNode.addProperty("visible", true);
        assertTrue(InstallerDriver.launcherHomeVisible(ui));

        ui.getAsJsonArray("screens").add(screen.deepCopy());
        assertThrows(IOException.class, () -> InstallerDriver.launcherHomeVisible(ui));
    }

    @Test void compositeReadUsesOneBeforeAndOneAfterBootBoundary() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var initial = new InstallerDriver.BootData("boot", true, true, new com.google.gson.JsonObject(), java.nio.file.Path.of("before"));
        String result = InstallerDriver.inReadyBoot(() -> { calls.incrementAndGet(); return initial; }, before -> {
            assertSame(initial, before);
            return before.id();
        });
        assertEquals("boot", result);
        assertEquals(2, calls.get());
    }
    @Test void captureReadsAllEvidenceWithinOneReadyBootBoundary() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        String result = InstallerDriver.inReadyBoot("boot", () -> {
            reads.incrementAndGet();
            return captureBoot("boot", true, true);
        }, () -> {
            assertEquals(1, reads.get());
            return "verified evidence";
        });
        assertEquals("verified evidence", result);
        assertEquals(2, reads.get());
    }

    @Test void captureRejectsForeignOrUnreadyInitialBootBeforeReadingEvidence() {
        for (var boundary : List.of(captureBoot("foreign", true, true),
                captureBoot("boot", false, true), captureBoot("boot", true, false))) {
            AtomicInteger body = new AtomicInteger();
            assertThrows(IOException.class, () -> InstallerDriver.inReadyBoot("boot", () -> boundary, () -> body.incrementAndGet()));
            assertEquals(0, body.get());
        }
    }

    @Test void captureDiscardsEvidenceWhenTheFinalBootOrPolicyChanges() {
        for (var boundary : List.of(captureBoot("foreign", true, true),
                captureBoot("boot", false, true), captureBoot("boot", true, false))) {
            AtomicInteger reads = new AtomicInteger();
            assertThrows(IOException.class, () -> InstallerDriver.inReadyBoot("boot", () ->
                    reads.incrementAndGet() == 1 ? captureBoot("boot", true, true) : boundary,
                    () -> "must not be accepted"));
            assertEquals(2, reads.get());
        }
    }

    @Test void observationRetriesTransientReadsUnderOneDeadline() throws Exception {
        var reads = new AtomicInteger();
        var deadline = new java.util.concurrent.atomic.AtomicLong();
        var owner = new java.util.concurrent.atomic.AtomicReference<CliProcess.Control>();
        String value = InstallerDriver.awaitObservation("PW observation", Duration.ofSeconds(5), (scope, end) -> {
            int read = reads.getAndIncrement();
            if (read == 0) {
                owner.set(scope);
                deadline.set(end);
                throw new ru.voboost.voyemu.UiEvidence.Unavailable("durable state unavailable");
            }
            assertSame(owner.get(), scope);
            assertEquals(deadline.get(), end);
            if (read == 1) throw new ru.voboost.tests.agents.ClusterObservation.Pending("delivery pending");
            if (read == 2) return null;
            return "applied";
        });
        assertEquals("applied", value);
        assertEquals(4, reads.get());
        assertThrows(IOException.class, owner.get()::check);
    }

    @Test void observationStopsOnOwnerChange() {
        var reads = new AtomicInteger();
        var foreignOwner = new IOException("owner changed");
        var failure = assertThrows(IOException.class, () -> InstallerDriver.awaitObservation(
                "PW observation", Duration.ofSeconds(5), (scope, deadline) -> {
                    if (reads.incrementAndGet() == 1)
                        throw new ru.voboost.tests.agents.ClusterObservation.Pending("delivery pending");
                    throw foreignOwner;
                }));
        assertSame(foreignOwner, failure);
        assertEquals(2, reads.get());
    }

    @Test void expiredObservationRetainsTheLastKnownTargetState() {
        var reads = new AtomicInteger();
        var pending = new ru.voboost.tests.agents.ClusterObservation.Pending("native delivery is pending");
        var failure = assertThrows(IOException.class, () -> InstallerDriver.awaitObservation(
                "PW capture context", Duration.ofSeconds(2), (scope, deadline) -> {
                    if (reads.incrementAndGet() == 1) throw pending;
                    Thread.sleep(scope.remaining().toMillis() + 20);
                    scope.check();
                    return "applied";
                }));
        assertEquals("PW capture context: required state not confirmed (native delivery is pending)", failure.getMessage());
        assertSame(pending, failure.getCause());
        assertEquals(2, reads.get());
    }

    @Test void sdkPowerToggleRequiresCurrentKnownOppositeDisplayAndAccBeforeInput()throws Exception {
        String boot="12345678-1234-1234-1234-123456789abc",session="a".repeat(32);
        for(boolean awake:new boolean[]{true,false}) {
            JsonObject system=new JsonObject(),value=new JsonObject(),power=new JsonObject(),receipt=new JsonObject(),acc=new JsonObject();
            system.addProperty("boot_id",boot);value.addProperty("boot_id",boot);system.add("value",value);value.add("power",power);
            power.addProperty("status","ready");power.addProperty("complete",true);power.addProperty("display_ready",true);
            power.addProperty("wakefulness",awake?"Awake":"Asleep");power.addProperty("display_state",awake?"ON":"OFF");
            acc.addProperty("raw",awake?2:0);receipt.add("acc",acc);
            var can=new ru.voboost.voyemu.VehicleCan.PowerSnapshot(boot,session,"source",42,"1","2","1",awake?2:0,receipt);
            InstallerDriver.requirePowerKeyPrior(system,can,session,boot,awake);
            assertThrows(IOException.class,()->InstallerDriver.requirePowerKeyPrior(system,can,session,boot,!awake));
            assertThrows(IOException.class,()->InstallerDriver.requirePowerKeyPrior(system,can,"b".repeat(32),boot,awake));
            JsonObject foreign=system.deepCopy();foreign.getAsJsonObject("value").addProperty("boot_id","foreign");
            assertThrows(IOException.class,()->InstallerDriver.requirePowerKeyPrior(foreign,can,session,boot,awake));
            JsonObject partial=system.deepCopy();partial.getAsJsonObject("value").getAsJsonObject("power").addProperty("complete",false);
            assertThrows(IOException.class,()->InstallerDriver.requirePowerKeyPrior(partial,can,session,boot,awake));
            acc.addProperty("raw",awake?0:2);
            var wrongAcc=new ru.voboost.voyemu.VehicleCan.PowerSnapshot(boot,session,"source",42,"1","2","1",awake?0:2,receipt);
            assertThrows(IOException.class,()->InstallerDriver.requirePowerKeyPrior(system,wrongAcc,session,boot,awake));
        }
    }

    @Test void iconOnlyRouteKeepsNormalPreparationAndVehicleOwnership()throws Exception {
        InstallerDriver.requireVehicleStartAt("full",false,"require-absent");
        InstallerDriver.requireVehicleStartAt("pw-icon",true,"verify-installed");
        InstallerDriver.requireVehicleStartAt("pw-readiness",true,"verify-installed");
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("pw-readiness",false,"verify-installed"));
        InstallerDriver.requireVehicleStartAt("fev",true,"verify-installed");
        InstallerDriver.requireVehicleStartAt("fev-oem",true,"verify-installed");
        InstallerDriver.requireVehicleStartAt("fev-finish",true,"verify-installed");
        InstallerDriver.requireVehicleStartAt("remove",true,"verify-installed");
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("remove",false,"verify-installed"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("remove",true,"require-absent"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev-finish",false,"verify-installed"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev-finish",true,"require-absent"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev-oem",false,"verify-installed"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev-oem",true,"require-absent"));
        for(String preparation:List.of("require-absent","uninstall","reapply"))
            assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev",true,preparation));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("fev",false,"verify-installed"));
        for(String preparation:List.of("require-absent","uninstall","reapply"))
            InstallerDriver.requireVehicleStartAt("pw-icon",true,preparation);
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("pw-icon",false,"verify-installed"));
        assertThrows(IOException.class,()->InstallerDriver.requireVehicleStartAt("foreign",true,"verify-installed"));
    }

    @Test void firstInstallBootCanBeObservedBeforeAndroidIsReadyOrAfterSchedulingRebootTwo() throws Exception {
        String boot = "12345678-1234-1234-1234-123456789abc";
        String manifest = "a".repeat(64);
        JsonObject report = new JsonObject();
        report.addProperty("operation", "install");
        report.addProperty("transactionId", manifest);
        report.addProperty("bootId", boot);
        report.addProperty("phase", "install-agents");
        report.addProperty("outcome", "running");
        report.addProperty("rebootCount", 1);
        InstallerDriver.requireFirstInstallBoot(report, manifest, boot);

        report.addProperty("rebootCount", 2);
        assertThrows(IOException.class, () -> InstallerDriver.requireFirstInstallBoot(report, manifest, boot));
        report.addProperty("phase", "install-reboot-second");
        report.addProperty("outcome", "reboot-required");
        InstallerDriver.requireFirstInstallBoot(report, manifest, boot);
        assertThrows(IOException.class, () -> InstallerDriver.requireFirstInstallBoot(report, manifest, "foreign-boot"));
        assertThrows(IOException.class, () -> InstallerDriver.requireFirstInstallBoot(report, "other-candidate", boot));
        report.addProperty("phase", "install-complete");
        report.addProperty("outcome", "complete");
        assertThrows(IOException.class, () -> InstallerDriver.requireFirstInstallBoot(report, manifest, boot));
    }

    @Test void agentPreparationRequiresTheOwnedHomeAndBothDisplays() throws Exception {
        JsonObject delivery = JsonParser.parseString("""
                {"guest_acknowledged":true,"home":{"status":"visible_on_primary",
                "component":"com.qinggan.app.launcher/com.qinggan.app.launcher.activity.MainActivity",
                "display_id":0},"displays":{"status":"both_guest_displays_ready"}}
                """).getAsJsonObject();
        InstallerDriver.requireAgentStartupHome(delivery);
        for (String field : List.of("guest_acknowledged", "home", "displays")) {
            JsonObject absent = delivery.deepCopy();
            absent.remove(field);
            assertThrows(IOException.class, () -> InstallerDriver.requireAgentStartupHome(absent), field);
        }
        delivery.getAsJsonObject("home").addProperty("display_id", 1);
        assertThrows(IOException.class, () -> InstallerDriver.requireAgentStartupHome(delivery));
    }

    @Test void missedEarlyInstallBootRequiresItsOwnOrderedJournalEvidence() throws Exception {
        String transaction = "candidate-manifest";
        String stock = "da607a02-5df3-4e09-9619-c5f6a1bcf61b";
        String first = "3c72d63c-8caf-4e2d-908a-3c668ac85cec";
        String terminal = "30378ae8-a99d-4f6b-b2c4-14bbdfec64ff";
        JsonArray history = new JsonArray();
        history.add(installProgress(transaction, stock, "install-reboot-first", "reboot-required", 1, 17));
        history.add(installProgress(transaction, first, "install-agents", "running", 1, 19));
        history.add(installProgress(transaction, first, "install-reboot-second", "reboot-required", 2, 23));
        history.add(installProgress(transaction, terminal, "install-runtime-verify", "running", 2, 25));
        history.add(installProgress(transaction, terminal, "install-complete", "complete", 2, 36));
        assertEquals(first, InstallerDriver.retainedFirstInstallBoot(history, transaction, stock, terminal, 36));

        JsonArray missing = history.deepCopy();
        missing.remove(1);
        assertThrows(IOException.class,
                () -> InstallerDriver.retainedFirstInstallBoot(missing, transaction, stock, terminal, 36));
        assertThrows(IOException.class,
                () -> InstallerDriver.retainedFirstInstallBoot(history, "other-candidate", stock, terminal, 36));
        assertThrows(IOException.class,
                () -> InstallerDriver.retainedFirstInstallBoot(history, transaction, stock, terminal, 37));

        JsonArray reversed = history.deepCopy();
        reversed.add(reversed.remove(1));
        assertThrows(IOException.class,
                () -> InstallerDriver.retainedFirstInstallBoot(reversed, transaction, stock, terminal, 36));

        JsonArray aliased = history.deepCopy();
        aliased.get(1).getAsJsonObject().addProperty("bootId", terminal);
        aliased.get(2).getAsJsonObject().addProperty("bootId", terminal);
        assertThrows(IOException.class,
                () -> InstallerDriver.retainedFirstInstallBoot(aliased, transaction, stock, terminal, 36));
    }

    private static JsonObject installProgress(String transaction, String boot, String phase, String outcome,
            int reboots, int sequence) {
        JsonObject entry = new JsonObject();
        entry.addProperty("schemaVersion", 1);
        entry.addProperty("transactionId", transaction);
        entry.addProperty("bootId", boot);
        entry.addProperty("phase", phase);
        entry.addProperty("outcome", outcome);
        entry.addProperty("rebootCount", reboots);
        entry.addProperty("statusSequence", sequence);
        entry.add("message", com.google.gson.JsonNull.INSTANCE);
        return entry;
    }

    @Test void installedContinuationRequiresTheActualNativeOperationToBeComplete()throws Exception {
        JsonObject operation=new JsonObject();operation.addProperty("schemaVersion",1);operation.addProperty("operation","update");
        operation.addProperty("phase","update-product-complete");operation.addProperty("outcome","complete");
        operation.addProperty("transactionId","a".repeat(64));operation.addProperty("bootId","12345678-1234-1234-1234-123456789abc");
        operation.add("error",com.google.gson.JsonNull.INSTANCE);InstallerDriver.requireInstalledTerminal(operation);
        JsonObject install=operation.deepCopy();install.addProperty("operation","install");install.addProperty("phase","install-complete");InstallerDriver.requireInstalledTerminal(install);
        for(String field:List.of("schemaVersion","operation","phase","outcome","transactionId","bootId","error")) {
            JsonObject invalid=operation.deepCopy();invalid.addProperty(field,"not-complete");
            assertThrows(IOException.class,()->InstallerDriver.requireInstalledTerminal(invalid),field);
        }
        JsonObject pending=operation.deepCopy();pending.addProperty("phase","update-product-system-helper-requested");pending.addProperty("outcome","running");
        assertThrows(IOException.class,()->InstallerDriver.requireInstalledTerminal(pending));
        assertThrows(IOException.class,()->InstallerDriver.requireInstalledTerminal(new JsonObject()));
    }

    @Test void normalUpdateBindsItsReceiptToTheActualRebootCount() throws Exception {
        String before = "12345678-1234-1234-1234-123456789abc";
        String after = "22345678-1234-1234-1234-123456789abc";
        String tx = "a".repeat(64);
        String stdout = "Update completed: transaction " + tx + "\n";
        JsonObject report = json("{\"schemaVersion\":1,\"operation\":\"update\","
                + "\"phase\":\"update-product-complete\",\"outcome\":\"complete\","
                + "\"transactionId\":\"" + tx + "\",\"bootId\":\"" + before
                + "\",\"rebootCount\":0,\"error\":null}");
        assertEquals(tx, InstallerDriver.updateTerminal(stdout, before, before, report));
        assertThrows(IOException.class, () -> InstallerDriver.updateTerminal(stdout, after, before, report));
        report.addProperty("rebootCount", 1);
        report.addProperty("bootId", after);
        assertEquals(tx, InstallerDriver.updateTerminal(stdout, before, after, report));
        assertThrows(IOException.class, () -> InstallerDriver.updateTerminal(
                stdout.replace("Update", "Install"), before, after, report));
    }

    @Test void normalReapplyIsVehicleScopedAndBindsTheRealUpdateTransactionToItsChangedBoot()throws Exception {
        InstallerDriver.requirePreparationMode("reapply",true);
        assertThrows(IOException.class,()->InstallerDriver.requirePreparationMode("reapply",false));
        assertThrows(IOException.class,()->InstallerDriver.requirePreparationMode("unrecognized",true));
        String before="12345678-1234-1234-1234-123456789abc",after="22345678-1234-1234-1234-123456789abc",tx="a".repeat(64);
        String stdout="Install completed: transaction "+tx+"\n";
        JsonObject report=json("{\"schemaVersion\":1,\"operation\":\"update\",\"outcome\":\"complete\",\"transactionId\":\""+tx+"\",\"bootId\":\""+after+"\",\"rebootCount\":2,\"error\":null}");
        assertEquals(tx,InstallerDriver.reapplyTerminal(stdout,before,after,report));
        for(String invalid:List.of(stdout+stdout,stdout.replace(tx,"b".repeat(64)),stdout.replace("\n","")))
            assertThrows(IOException.class,()->InstallerDriver.reapplyTerminal(invalid,before,after,report));
        assertThrows(IOException.class,()->InstallerDriver.reapplyTerminal(stdout,after,after,report));
        for(String field:List.of("operation","outcome","transactionId","bootId","error")) {
            JsonObject invalid=report.deepCopy();invalid.addProperty(field,"foreign");
            assertThrows(IOException.class,()->InstallerDriver.reapplyTerminal(stdout,before,after,invalid));
        }
    }

    @Test void retainedReapplyRequiresItsKnownSuccessfulProcessWithoutLaunchingTheDetachedBinary(@TempDir Path directory)throws Exception {
        String before="12345678-1234-1234-1234-123456789abc",after="22345678-1234-1234-1234-123456789abc",tx="a".repeat(64);
        Path detached=directory.resolve("detached.app/Contents/MacOS/voboost-installer");
        JsonObject input=new JsonObject();input.addProperty("phase","vehicle-reapply");input.addProperty("binary",detached.toString());input.addProperty("device","emulator-5588");input.addProperty("priorBoot",before);
        JsonArray command=new JsonArray();for(String arg:List.of(detached.toString(),"--install","--force","--device","emulator-5588"))command.add(arg);
        JsonObject process=new JsonObject();process.add("command",command);input.add("process",process);
        JsonObject completed=new JsonObject();completed.addProperty("schemaVersion",1);completed.add("command",command.deepCopy());completed.addProperty("exit",0);
        String stdout="Install completed: transaction "+tx+"\n";
        JsonObject operation=json("{\"schemaVersion\":1,\"operation\":\"update\",\"outcome\":\"complete\",\"transactionId\":\""+tx+"\",\"bootId\":\""+after+"\",\"rebootCount\":2,\"error\":null}");
        assertFalse(Files.exists(detached));
        assertEquals(tx,InstallerDriver.reapplyReceipt(input,completed,stdout,after,operation));
        assertFalse(Files.exists(detached));
        for(int index:java.util.stream.IntStream.range(0,command.size()).toArray()) {
            JsonObject foreign=input.deepCopy();foreign.getAsJsonObject("process").getAsJsonArray("command").set(index,new com.google.gson.JsonPrimitive("foreign"));
            assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(foreign,completed,stdout,after,operation));
        }
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,new JsonObject(),stdout,after,operation));
        for(int exit:List.of(-1,1)) {
            JsonObject invalid=completed.deepCopy();invalid.addProperty("exit",exit);
            assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,invalid,stdout,after,operation));
        }
        JsonObject unknown=completed.deepCopy();unknown.remove("exit");
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,unknown,stdout,after,operation));
        JsonObject textualExit=completed.deepCopy();textualExit.addProperty("exit","0");
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,textualExit,stdout,after,operation));
        JsonObject extra=completed.deepCopy();extra.addProperty("unknown",true);
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,extra,stdout,after,operation));
        JsonObject foreignExit=completed.deepCopy();foreignExit.getAsJsonArray("command").set(0,new com.google.gson.JsonPrimitive("/another/installer"));
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,foreignExit,stdout,after,operation));
        JsonObject foreignTx=operation.deepCopy();foreignTx.addProperty("transactionId","b".repeat(64));
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,completed,stdout,after,foreignTx));
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,completed,stdout,before,operation));
        assertThrows(IOException.class,()->InstallerDriver.reapplyReceipt(input,completed,stdout,"32345678-1234-1234-1234-123456789abc",operation));
    }

    @Test void scopedVehicleInstallUsesAnAdmittedLifecyclePhase() throws Exception {
        InstallerDriver.requireInstallPhase(InstallerDriver.VEHICLE_INSTALL_PHASE);
        for (String phase : List.of("first", "second", "previous", "reinstall", "after-settings")) {
            InstallerDriver.requireInstallPhase(phase);
        }
        assertFalse(InstallerDriver.uninstallPreparation("updated"));
        assertThrows(IOException.class, () -> InstallerDriver.requireInstallPhase("vehicle-only"));
    }

    @Test void retainedInstallRequiresItsSuccessfulCliAndVerifiedBootMonitor(@TempDir Path directory) throws Exception {
        String prior = "12345678-1234-1234-1234-123456789abc";
        String boot = "22345678-1234-1234-1234-123456789abc";
        String manifest = "a".repeat(64);
        JsonObject input = new JsonObject();
        input.addProperty("manifest", manifest);
        input.addProperty("device", "emulator-5588");
        input.addProperty("priorBoot", prior);
        JsonArray command = new JsonArray();
        for (String argument : List.of(directory.resolve("detached-installer").toString(),
                "--install", "--device", "emulator-5588")) command.add(argument);
        JsonObject process = new JsonObject();
        process.add("command", command);
        input.add("process", process);
        JsonObject completed = new JsonObject();
        completed.addProperty("schemaVersion", 1);
        completed.add("command", command.deepCopy());
        completed.addProperty("exit", 0);
        completed.addProperty("acceptanceVerified", true);
        JsonObject nativeOperation = json("{\"schemaVersion\":1,\"operation\":\"install\","
                + "\"phase\":\"install-complete\",\"outcome\":\"complete\","
                + "\"transactionId\":\"" + manifest + "\",\"bootId\":\"" + boot
                + "\",\"rebootCount\":2,\"error\":null}");
        String stdout = "Install completed: transaction " + manifest + "\n";
        assertEquals(nativeOperation, InstallerDriver.installReceipt(input, completed, stdout, boot, nativeOperation));
        assertFalse(Files.exists(Path.of(command.get(0).getAsString())));
        for (String field : List.of("exit", "acceptanceVerified", "command", "schemaVersion")) {
            JsonObject missing = completed.deepCopy();
            missing.remove(field);
            assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, missing, stdout, boot, nativeOperation));
        }
        for (int exit : List.of(-1, 1, 124)) {
            JsonObject failed = completed.deepCopy();
            failed.addProperty("exit", exit);
            assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, failed, stdout, boot, nativeOperation));
        }
        JsonObject unaccepted = completed.deepCopy();
        unaccepted.addProperty("acceptanceVerified", false);
        assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, unaccepted, stdout, boot, nativeOperation));
        JsonObject textualExit = completed.deepCopy();
        textualExit.addProperty("exit", "0");
        assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, textualExit, stdout, boot, nativeOperation));
        JsonObject legacy = input.deepCopy();
        legacy.getAsJsonObject("process").getAsJsonArray("command").add("--emulator-install-acceptance");
        assertThrows(IOException.class, () -> InstallerDriver.installReceipt(legacy, completed, stdout, boot, nativeOperation));
        assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, completed, "", boot, nativeOperation));
        assertThrows(IOException.class, () -> InstallerDriver.installReceipt(input, completed, stdout, prior, nativeOperation));
    }

    @Test void installCompletionRequiresCurrentSecondBootWithoutRelyingOnHomeUi() throws Exception {
        String boot = "12345678-1234-1234-1234-123456789abc";
        String otherBoot = "22345678-1234-1234-1234-123456789abc";
        String manifest = "a".repeat(64);
        JsonObject finished = json("""
                {"schemaVersion":1,"operation":"install","phase":"install-complete","outcome":"complete",
                 "transactionId":"%s","bootId":"%s","rebootCount":2,"error":null}
                """.formatted(manifest, boot));
        InstallerDriver.BootData terminal = new InstallerDriver.BootData(boot, true, true, finished, null);
        InstallerDriver.requireInstallTerminalAtBoot(terminal, manifest, boot);
        assertThrows(IOException.class, () -> InstallerDriver.requireInstallTerminalAtBoot(terminal, manifest, otherBoot));
        assertThrows(IOException.class, () -> InstallerDriver.requireInstallTerminalAtBoot(terminal, "b".repeat(64), boot));
        for (boolean[] flags : List.of(new boolean[] {false, true}, new boolean[] {true, false})) {
            var unready = new InstallerDriver.BootData(boot, flags[0], flags[1], finished, null);
            assertThrows(IOException.class, () -> InstallerDriver.requireInstallTerminalAtBoot(unready, manifest, boot));
        }
        JsonObject first = finished.deepCopy(); first.addProperty("rebootCount", 1);
        JsonObject active = finished.deepCopy(); active.addProperty("phase", "install-runtime-verify");
        JsonObject stale = finished.deepCopy(); stale.addProperty("bootId", otherBoot);
        for (JsonObject journal : List.of(first, active, stale)) {
            var incomplete = new InstallerDriver.BootData(boot, true, true, journal, null);
            assertThrows(IOException.class, () -> InstallerDriver.requireInstallTerminalAtBoot(incomplete, manifest, boot));
        }
    }

    @Test void detachedInstallWaitsForTheFirstAuthenticatedClusterObservation() throws Exception {
        String catalog = "a".repeat(64);
        JsonObject pending = json("""
                {"schemaVersion":1,"domain":"cluster","catalogSha256":"%s","deliveryState":"idle",
                 "bootId":null,"daemonEpoch":null,"observationRevision":0}
                """.formatted(catalog));
        assertFalse(InstallerDriver.detachedClusterConfirmed(pending, catalog));
        JsonObject unavailable = pending.deepCopy();
        unavailable.addProperty("deliveryState", "unavailable");
        assertFalse(InstallerDriver.detachedClusterConfirmed(unavailable, catalog));

        JsonObject confirmed = pending.deepCopy();
        confirmed.addProperty("bootId", "b".repeat(64));
        confirmed.addProperty("daemonEpoch", "c".repeat(64));
        confirmed.addProperty("observationRevision", 12);
        assertTrue(InstallerDriver.detachedClusterConfirmed(confirmed, catalog));
        assertThrows(IOException.class, () -> InstallerDriver.detachedClusterConfirmed(confirmed, "d".repeat(64)));

        JsonObject invalid = pending.deepCopy();
        invalid.remove("daemonEpoch");
        assertThrows(IOException.class, () -> InstallerDriver.detachedClusterConfirmed(invalid, catalog));
        JsonObject rejected = pending.deepCopy();
        rejected.addProperty("deliveryState", "failed");
        assertThrows(IOException.class, () -> InstallerDriver.detachedClusterConfirmed(rejected, catalog));
    }

    @Test void exactEmulatorEndpointNeverAcceptsPhysicalOrMalformedDevice() {
        for (String device : List.of("emulator-5588", "emulator-1024", "emulator-65534")) assertTrue(InstallerDriver.emulator(device));
        for (String device : List.of("1234567", "127.0.0.1:5589", "emulator-5589", "emulator-05588", "emulator-0", "emulator-65535", "emulator-65536", "emulator-+5588"))
            assertFalse(InstallerDriver.emulator(device), device);
    }
    @Test void normalAbsenceRequiresEveryExactCheckAndRejectsEmergencyReceipt() throws Exception {
        String receipt = "{\"transactionId\":\"" + "a".repeat(64) + "\",\"bootId\":\"12345678-1234-1234-1234-123456789abc\",\"checks\":[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]}";
        InstallerDriver.requireAbsence(json(receipt));
        for (String invalid : List.of(receipt.replace(",\"policy\"", ""), receipt.replace(",\"localization-overlays\"", ""), receipt.replace("\"package\"", "\"emergency\""),
                receipt.replace("transactionId", "state").replace("a".repeat(64), "emergency-removed")))
            assertThrows(IOException.class, () -> InstallerDriver.requireAbsence(json(invalid)));
    }
    @Test void emergencyAbsenceIsAllowedOnlyForExplicitPreparation() throws Exception {
        String receipt = "{\"state\":\"emergency-removed\",\"bootId\":\"12345678-1234-1234-1234-123456789abc\",\"checks\":[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]}";
        InstallerDriver.requirePreparationAbsence(json(receipt));
        assertThrows(IOException.class, () -> InstallerDriver.requireAbsence(json(receipt)));
        for (String invalid : List.of(receipt.replace(",\"policy\"", ""), receipt.replace("12345678-1234-1234-1234-123456789abc", "garbage"), receipt.replace("\"state\":", "\"unknown\":1,\"state\":")))
            assertThrows(IOException.class, () -> InstallerDriver.requirePreparationAbsence(json(invalid)));
    }
    @Test void rawAbsenceRejectsDuplicateFieldsAndFinalAlreadyAbsent() throws Exception {
        String before = "12345678-1234-1234-1234-123456789abc", after = "22345678-1234-1234-1234-123456789abc";
        String checks = "[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]";
        String normal = "{\"transactionId\":\"" + "a".repeat(64) + "\",\"bootId\":\"" + after + "\",\"checks\":" + checks + "}";
        InstallerDriver.absenceReceipt(normal, false, before);
        IOException partial = assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(
                "{\"state\":\"partial\",\"android\":{\"state\":\"android-clean\"},\"pendingDomains\":[\"cluster\"]}",
                true, before));
        assertEquals("Android cleanup verified, QNX removal still awaiting signed confirmation", partial.getMessage());

        String absent = "{\"state\":\"already-absent\",\"bootId\":\"" + before + "\",\"checks\":" + checks + "}";
        InstallerDriver.absenceReceipt(absent, true, before);
        assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(absent, false, before));
        assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(normal.replace(after, before), false, before));
        for (boolean preparation : List.of(true, false)) {
            assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(normal.replace("\"bootId\":", "\"bootId\":\"garbage\",\"bootId\":"), preparation, before));
            assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(normal.replace("\"checks\":", "\"checks\":[],\"checks\":"), preparation, before));
        }
    }
    @Test void duplicateReceiptKeysAreRejectedBeforeGsonCollapsesThem() throws Exception {
        String raw = "{\"transactionId\":\"" + "a".repeat(64) + "\",\"bootId\":\"bad\",\"bootId\":\"22345678-1234-1234-1234-123456789abc\",\"checks\":[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]}";
        assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(raw, true, "12345678-1234-1234-1234-123456789abc"));
    }
    @Test void recoveryEventIsClosedCanonicalAndBindsAChangedBoot() throws Exception {
        String event = "VBI_CACHE_RECOVERY_BOOT|{\"schemaVersion\":1,\"operation\":\"cache-recovery-boot\",\"attemptToken\":\"" + "a".repeat(64)
            + "\",\"priorBootId\":\"12345678-1234-1234-1234-123456789abc\",\"bootId\":\"22345678-1234-1234-1234-123456789abc\",\"state\":\"waiting\"}";
        InstallerDriver.recoveryEvent(event);
        for (String invalid : List.of(event.replace("22345678", "12345678"), event.replace("\"schemaVersion\":1", "\"schemaVersion\":\"1\""),
                event.replace("\"state\":\"waiting\"", "\"state\":\"waiting\",\"unknown\":1"), event.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1")))
            assertThrows(IOException.class, () -> InstallerDriver.recoveryEvent(invalid));
    }
    @Test void cyclicAndFinalRemovalRequireActualNormalRemovalInsteadOfEmergencyAbsence() throws Exception {
        String before = "12345678-1234-1234-1234-123456789abc", after = "22345678-1234-1234-1234-123456789abc";
        String checks = "[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]";
        String normal = "{\"transactionId\":\"" + "a".repeat(64) + "\",\"bootId\":\"" + after + "\",\"checks\":" + checks + "}";
        String emergency = "{\"state\":\"emergency-removed\",\"bootId\":\"" + after + "\",\"checks\":" + checks + "}";
        for (String phase : List.of("cycle", "final")) {
            InstallerDriver.absenceReceipt(normal, InstallerDriver.uninstallPreparation(phase), before);
            assertThrows(IOException.class, () -> InstallerDriver.absenceReceipt(emergency, InstallerDriver.uninstallPreparation(phase), before));
        }
        InstallerDriver.absenceReceipt(emergency, InstallerDriver.uninstallPreparation("preparation"), before);
    }
    @Test void settingsObserverRequiresExactEndpointPriorBootAndNormalNewBootAbsence() throws Exception {
        String before = "12345678-1234-1234-1234-123456789abc", after = "22345678-1234-1234-1234-123456789abc";
        String absence = "{\"transactionId\":\"" + "a".repeat(64) + "\",\"bootId\":\"" + after + "\",\"checks\":[\"root\",\"app-data\",\"init-file\",\"package\",\"app-op\",\"mounts\",\"processes\",\"init-services\",\"localization-overlays\",\"policy\"]}";
        String receipt = "{\"schemaVersion\":1,\"serial\":\"emulator-5588\",\"bootIdBefore\":\"" + before + "\",\"absence\":" + absence + ",\"enforcing\":true}";
        assertEquals(after, InstallerDriver.settingsAbsence(receipt, "emulator-5588", before).get("bootId").getAsString());
        for (String invalid : List.of(receipt.replace("emulator-5588", "emulator-5590"), receipt.replace(after, before),
                receipt.replace("true", "false"), receipt.replace(",\"policy\"", ""), receipt.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1"),
                receipt.replace("\"checks\":", "\"checks\":[],\"checks\":"), receipt.replace("\"enforcing\":true", "\"enforcing\":true,\"extra\":1")))
            assertThrows(IOException.class, () -> InstallerDriver.settingsAbsence(invalid, "emulator-5588", before));
        assertThrows(IOException.class, () -> InstallerDriver.settingsAbsence(receipt, "emulator-5588", after));
    }
    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }    @Test void fixedFixtureReceiptsRejectMixedFailureEmptyAndUnboundedSuccessNoise() throws Exception {
        InstallerDriver.fixtureSuccess("Success\n",true);InstallerDriver.fixtureSuccess("Performing Streamed Install\nSuccess\n",true);InstallerDriver.fixtureSuccess("Success\n",false);
        for(String body:List.of("","Success","Success\nFailure [denied]\n","permission denied\n","Success\r\n","prefix\nSuccess\n"))
            for(boolean install:List.of(false,true)) assertThrows(IOException.class,()->InstallerDriver.fixtureSuccess(body,install));
        assertThrows(IOException.class,()->InstallerDriver.fixtureSuccess("Performing Streamed Install\nSuccess\n",false));
    }
    @Test void fixtureCleanupRequiresOriginalAbsenceAndSameExactOwnerWithoutReplay() throws Exception {
        JsonObject owner=json("{\"schemaVersion\":1,\"id\":\"12345678-1234-1234-1234-123456789abc\",\"sessionId\":\"session\",\"serial\":\"emulator-5554\",\"manifest\":\"manifest\",\"package\":\"ru.voboost.tests.launcherfixture\",\"initialBoot\":\"12345678-1234-1234-1234-123456789abc\",\"initialPresent\":false,\"state\":\"installed\",\"installReceipt\":\"Success\\n\"}");
        InstallerDriver.requireFixtureOwner(owner,"session","emulator-5554","manifest");
        for(String field:List.of("sessionId","serial","manifest","package","id","initialBoot","installReceipt")) {
            JsonObject wrong=owner.deepCopy();wrong.addProperty(field,"foreign");assertThrows(IOException.class,()->InstallerDriver.requireFixtureOwner(wrong,"session","emulator-5554","manifest"),field);
        }
        for(String state:List.of("installing","removing","removed","unknown")) {JsonObject wrong=owner.deepCopy();wrong.addProperty("state",state);assertThrows(IOException.class,()->InstallerDriver.requireFixtureOwner(wrong,"session","emulator-5554","manifest"));}
        JsonObject preexisting=owner.deepCopy();preexisting.addProperty("initialPresent",true);assertThrows(IOException.class,()->InstallerDriver.requireFixtureOwner(preexisting,"session","emulator-5554","manifest"));
        JsonObject string=owner.deepCopy();string.addProperty("initialPresent","false");assertThrows(IOException.class,()->InstallerDriver.requireFixtureOwner(string,"session","emulator-5554","manifest"));
    }
    @Test void fixtureMustAppendThenMoveAndRetainTheWholeObservedOrder() throws Exception {
        List<String> stock=List.of("OEM A","OEM B","OEM C"),installed=List.of("OEM A","OEM B","OEM C","Voboost Fixture");
        List<String> expected=InstallerDriver.movedFixtureOrder(stock,installed);assertEquals(List.of("Voboost Fixture","OEM A","OEM B","OEM C"),expected);
        InstallerDriver.requireFixtureFirst(expected,List.copyOf(expected));
        assertThrows(IOException.class,()->InstallerDriver.requireFixtureFirst(expected,installed));
        assertThrows(IOException.class,()->InstallerDriver.requireFixtureFirst(expected,List.of("Voboost Fixture","OEM B","OEM A","OEM C")));
        assertThrows(IOException.class,()->InstallerDriver.movedFixtureOrder(stock,List.of("Voboost Fixture","OEM A","OEM B","OEM C")));
        assertThrows(IOException.class,()->InstallerDriver.movedFixtureOrder(List.of("Voboost Fixture"),List.of("Voboost Fixture","Voboost Fixture")));
        assertThrows(IOException.class,()->InstallerDriver.movedFixtureOrder(stock,List.of("OEM A","OEM B","Voboost Fixture")));
    }
    @Test void fixtureMetadataPreflightRejectsMissingForeignOrRelativeInputBeforeExperiment(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        JsonObject fixture=json("{\"package\":\"ru.voboost.tests.launcherfixture\",\"label\":\"Voboost Fixture\",\"source\":\"tests/emulator/agents/agent-launcher/app\",\"apk\":\"build/test-fixtures/launcher/voboost-launcher-fixture.apk\"}");
        java.nio.file.Path file=java.nio.file.Files.write(directory.resolve("fixture.apk"),new byte[]{1});InstallerDriver.requireLauncherFixture(file,fixture);
        assertThrows(IOException.class,()->InstallerDriver.requireLauncherFixture(directory.resolve("missing.apk"),fixture));
        assertThrows(IOException.class,()->InstallerDriver.requireLauncherFixture(java.nio.file.Path.of("relative.apk"),fixture));
        JsonObject foreign=fixture.deepCopy();foreign.addProperty("package","foreign.app");assertThrows(IOException.class,()->InstallerDriver.requireLauncherFixture(file,foreign));
        JsonObject empty=fixture.deepCopy();empty.addProperty("label","");assertThrows(IOException.class,()->InstallerDriver.requireLauncherFixture(file,empty));
    }
    @Test void nativeObservationFailurePreservesTheActualRejectionAndRawEvidence() {
        JsonObject response=json("""
            {"ok":false,"error":{"code":"TREE_REJECTED","outcome":"not_started","retryable":false,
            "message":"TREE_REJECTED: guest could not verify current UI tree; reason=application_window_unverified; error_type=IllegalStateException"}}
            """);
        var reply=new ru.voboost.voyemu.VoyemuClient.Reply(ru.voboost.voyemu.VoyemuClient.State.RESPONSE,null,4,response,"private transport diagnostics");
        var evidence=java.nio.file.Path.of("/private-run/settings-ui-806.json");
        String failure=InstallerDriver.nativeObservationFailure("settings-ui",evidence,reply).getMessage();
        assertTrue(failure.contains("native observation unavailable: settings-ui"));
        assertTrue(failure.contains("state=RESPONSE"));
        assertTrue(failure.contains("code=TREE_REJECTED"));
        assertTrue(failure.contains("outcome=not_started"));
        assertTrue(failure.contains("reason=application_window_unverified"));
        assertTrue(failure.contains(evidence.toString()));
        assertFalse(failure.contains(reply.diagnostic()));
    }
    @Test void unknownObservationKeepsItsStateWithoutCopyingTransportDiagnostics() {
        var reply=new ru.voboost.voyemu.VoyemuClient.Reply(ru.voboost.voyemu.VoyemuClient.State.UNKNOWN,null,null,null,"private ownership material");
        String failure=InstallerDriver.nativeObservationFailure("settings-ui",java.nio.file.Path.of("/private-run/settings-ui-807.json"),reply).getMessage();
        assertTrue(failure.contains("state=UNKNOWN"));
        assertFalse(failure.contains("code=TREE_REJECTED"));
        assertFalse(failure.contains(reply.diagnostic()));
    }
    @Test void rejectionSummaryIsBoundedAndCannotInsertLogLines() {
        JsonObject response=json("{\"ok\":false,\"error\":{}}");
        JsonObject error=response.getAsJsonObject("error");
        error.addProperty("code","X".repeat(1000));error.addProperty("outcome","Y".repeat(1000));
        error.addProperty("message","before\nforged\r\tline\u0000"+"Z".repeat(10000));
        var reply=new ru.voboost.voyemu.VoyemuClient.Reply(ru.voboost.voyemu.VoyemuClient.State.RESPONSE,null,4,response,"");
        String failure=InstallerDriver.nativeObservationFailure("settings-ui",java.nio.file.Path.of("/private-run/settings-ui-808.json"),reply).getMessage();
        assertTrue(failure.contains("message=before forged  line "));
        assertFalse(failure.chars().anyMatch(Character::isISOControl));
        assertTrue(failure.length()<1000);
        assertFalse(failure.contains("X".repeat(65)));assertFalse(failure.contains("Y".repeat(65)));
        assertFalse(failure.contains("Z".repeat(513)));
    }
    @Test void onlyTheObservedTransientTreeRejectionPermitsReadonlyResampling()throws Exception {
        JsonObject frame=json("""
            {"state":"RESPONSE","response":{"ok":false,"error":{"code":"TREE_REJECTED","outcome":"not_started",
            "message":"TREE_REJECTED: guest could not verify current UI tree; reason=application_window_unverified; error_type=IllegalStateException"}}}
            """);
        assertTrue(InstallerDriver.pendingUiObservation(frame));
        JsonObject rejected = frame.deepCopy();
        rejected.getAsJsonObject("response").getAsJsonObject("error").addProperty("retryable", false);
        assertFalse(InstallerDriver.pendingUiObservation(rejected));
        rejected.getAsJsonObject("response").getAsJsonObject("error").addProperty("retryable", "false");
        assertFalse(InstallerDriver.pendingUiObservation(rejected));
        for(String field:List.of("code","outcome","message")) {
            JsonObject wrong=frame.deepCopy();wrong.getAsJsonObject("response").getAsJsonObject("error").addProperty(field,"different");
            assertFalse(InstallerDriver.pendingUiObservation(wrong),field);
        }
        JsonObject unknown=frame.deepCopy();unknown.addProperty("state","UNKNOWN");assertFalse(InstallerDriver.pendingUiObservation(unknown));
        JsonObject ok=frame.deepCopy();ok.getAsJsonObject("response").addProperty("ok",true);assertFalse(InstallerDriver.pendingUiObservation(ok));
        JsonObject noError=frame.deepCopy();noError.getAsJsonObject("response").remove("error");assertFalse(InstallerDriver.pendingUiObservation(noError));
        assertFalse(InstallerDriver.pendingUiObservation(new JsonObject()));
    }

    @Test
    void doesNotResamplePrimaryWindowWithExplicitTerminalRejection() throws Exception {
        JsonObject result = json("""
                {"format":"voyemu.session.ui.v1","profile":"free-a9","session_id":"test-session",
                 "atomic_ui_state":false,"cluster":null,"multimedia":[
                  {"screen":"primary","status":"unavailable","complete":false,"nodes":[],"windows":[],
                   "error_code":"TREE_REJECTED","error":{"code":"TREE_REJECTED","outcome":"not_started",
                   "retryable":false,"message":"TREE_REJECTED: guest could not verify current UI tree; reason=application_window_unverified; error_type=IllegalStateException"}},
                  null]}
                """);
        IOException failure = assertThrows(ru.voboost.voyemu.SessionUi.Unavailable.class,
                () -> ru.voboost.voyemu.SessionUi.multimedia(result, "free-a9", "test-session", List.of("primary")));
        JsonObject retained = json("""
                {"state":"RESPONSE","response":{"ok":true}}
                """);
        retained.getAsJsonObject("response").add("result", result);
        assertFalse(InstallerDriver.pendingUiObservation(retained, failure));
    }

    @Test void oneObservationBudgetCoversTheAttachedTreeReadAndBoundsAHang() {
        // Run 0000003y, 897 reads of 14-15 windows: p99 1.478 s, slowest 2.654 s, plus about 0.2 s for the
        // process, the 4 MB reply and its parsing.
        long overhead = Duration.ofMillis(200).toNanos();
        long minimum = InstallerDriver.UI_OBSERVATION_NANOS, maximum = InstallerDriver.MAXIMUM_OBSERVATION_NANOS;
        assertTrue(minimum >= Duration.ofMillis(1478).toNanos() + overhead);
        assertTrue(minimum >= Duration.ofMillis(2654).toNanos() + overhead);
        assertEquals(minimum, InstallerDriver.observationBudgetNanos(0));
        assertEquals(minimum, InstallerDriver.observationBudgetNanos(minimum - 1));
        assertEquals(minimum, InstallerDriver.observationBudgetNanos(minimum));
        assertEquals(minimum + 1, InstallerDriver.observationBudgetNanos(minimum + 1));
        assertEquals(Duration.ofSeconds(4).toNanos(), InstallerDriver.observationBudgetNanos(Duration.ofSeconds(4).toNanos()));
        assertEquals(maximum, InstallerDriver.observationBudgetNanos(maximum));
        assertEquals(maximum, InstallerDriver.observationBudgetNanos(Duration.ofMinutes(4).toNanos()));
        assertTrue(maximum <= Duration.ofSeconds(5).toNanos(), "A hung read is abandoned within the former limit, not waited out");
    }

    @Test void aStepWithLessThanOneObservationLeftStillGetsItsRead(@TempDir Path directory) throws Exception {
        // The 41 lost reads of run 0000003y were issued with 0.12-1.58 s of the step left, under the 2.65 s the
        // slowest read needs; they were killed and reported as UNKNOWN instead of the step's own outcome.
        try (var harness = new SettingsHarness(directory, 2654, Observer.READ)) {
            JsonObject tree = harness.driver.settingsUi(harness.boot, System.nanoTime() + Duration.ofMillis(1200).toNanos());
            assertEquals(harness.boot, tree.get("boot_id").getAsString());
            assertEquals(List.of(3000), harness.requestedMs);
            assertEquals(List.of(Duration.ofSeconds(3)), harness.waits);
            harness.driver.settingsUi(harness.boot, System.nanoTime() + Duration.ofMillis(4000).toNanos());
            assertEquals(2, harness.requestedMs.size());
            assertTrue(harness.requestedMs.get(1) > 3000 && harness.requestedMs.get(1) <= 4000, harness.requestedMs::toString);
            assertTrue(harness.waits.get(1).compareTo(Duration.ofMillis(harness.requestedMs.get(1))) >= 0);
        }
    }

    @Test void aHungReadIsStillAbandonedWithinTheFormerLimit(@TempDir Path directory) throws Exception {
        try (var harness = new SettingsHarness(directory, 0, Observer.HANG)) {
            long started = System.nanoTime();
            IOException failure = assertThrows(IOException.class,
                    () -> harness.driver.settingsUi(harness.boot, started + Duration.ofSeconds(60).toNanos()));
            assertTrue(failure.getMessage().contains("state=UNKNOWN"), failure::getMessage);
            assertEquals(List.of(5000), harness.requestedMs, "A request never outlives the hang limit, whatever the step has left");
            assertTrue(harness.waits.get(0).compareTo(Duration.ofSeconds(59)) > 0, "The transport still lets a late retryable reply through");
            assertTrue(System.nanoTime() - started < Duration.ofSeconds(5).toNanos(), "An unknown read is not resampled");
        }
    }

    @Test void resamplingStopsWhenLessThanOneObservationRemains(@TempDir Path directory) throws Exception {
        try (var harness = new SettingsHarness(directory, 0, Observer.PENDING)) {
            long started = System.nanoTime(), deadline = started + Duration.ofSeconds(4).toNanos();
            IOException failure = assertThrows(IOException.class, () -> harness.driver.settingsUi(harness.boot, deadline));
            assertTrue(failure.getMessage().contains("code=TREE_TIMEOUT"), failure::getMessage);
            assertTrue(harness.requestedMs.size() > 1, "A pending rejection is resampled while one observation still fits");
            assertTrue(harness.requestedMs.stream().allMatch(ms -> ms >= 3000), harness.requestedMs::toString);
            assertTrue(System.nanoTime() < deadline, "No read starts once less than one observation remains");
        }
    }

    @Test void walksTheOemMenuUntilTheVoboostRowIsOnScreenBeforeTappingIt(@TempDir Path directory) throws Exception {
        // Run 0000003y: 31 cases re-read the appended entry below the fold of the left menu for 30 s each --
        // visible by its own flags, clip height 0, refused by the input API -- without one walk of the menu.
        // Reachable is a resolved tap target, never "visible": the menu is walked until the target resolves.
        try (var harness = new SettingsHarness(directory, 0, Observer.READ, new SettingsScene())) {
            Path evidence = harness.driver.verifySettingsTab();
            JsonObject tree = RunFiles.read(evidence);
            assertEquals(harness.boot, tree.get("boot_id").getAsString());
            assertTrue(ru.voboost.voyemu.UiEvidence.visibleText(ru.voboost.voyemu.UiEvidence.surface(tree, "primary"),
                    "com.qinggan.app.setting", "Voboost version"), "the tab proof carries the version heading");
            assertEquals(List.of("launch:com.qinggan.app.setting", "scroll", "tap"), harness.scene.inputs,
                    "one observed walk of the menu, then the tap: no tap is ever aimed at the clipped row");
            JsonObject tapped = harness.scene.taps.get(0).getAsJsonObject("expected").getAsJsonObject("target");
            assertEquals("Voboost", tapped.get("text").getAsString());
            assertEquals(590, tapped.getAsJsonObject("clipped_bounds").get("y").getAsInt(), "the tapped row is inside the 720 px screen");
        }
    }

    private enum Observer { READ, HANG, PENDING }

    /**
     * The OEM Setting scene of run 0000003y on a fake attached-tree observer: the appended Voboost entry is the
     * last row of the left menu and starts below the fold (visible by its own flags, {@code actionable_candidate}
     * false, clip height 0 at y=1170 of the 720 px screen). One observed walk of the menu brings it into the
     * viewport; the tap on it opens the tab, whose version heading then leads the content pane.
     */
    private static final class SettingsScene {
        static final String OWNER = "com.qinggan.app.setting";
        /** Every input the driver dispatched, in order. */
        final List<String> inputs = new java.util.ArrayList<>();
        final List<JsonObject> taps = new java.util.ArrayList<>();
        int walks;

        boolean handles(String operation) {
            return List.of("multimedia.launch", "input.gesture", "input.tap").contains(operation);
        }
        JsonObject apply(JsonObject call) {
            switch (call.get("op").getAsString()) {
                case "multimedia.launch" -> inputs.add("launch:" + call.get("package").getAsString());
                case "input.gesture" -> {
                    JsonObject target = call.getAsJsonObject("expected").getAsJsonObject("target");
                    if (!"scroll".equals(call.get("intent").getAsString()) || !OWNER.equals(target.get("package").getAsString())
                            || !"android.widget.ScrollView".equals(target.get("class").getAsString()))
                        throw new AssertionError("not an observed walk of the OEM menu: " + call);
                    inputs.add("scroll"); ++walks;
                }
                default -> { inputs.add("tap"); taps.add(call); }
            }
            return new JsonObject();
        }
        void populate(JsonObject slot) throws IOException {
            slot.addProperty("width", 1920); slot.addProperty("height", 720);
            slot.add("windows", RunFiles.parse("""
                {"values":[{"id":"window","type":1,"layer":3,"bounds":{"x":0,"y":0,"width":1920,"height":720},
                           "title":"Setting","package":"%s"}]}
                """.formatted(OWNER)).getAsJsonArray("values"));
            JsonArray nodes = new JsonArray();
            nodes.add(node("28", "27", "android.widget.ScrollView", ":id/layout_menu_setting_left", "", true, 175, 0, 268, 720));
            nodes.add(node("27", "", "android.widget.RelativeLayout", ":id/content_main_left_menu_layout", "", false, 175, 0, 268, 720));
            nodes.add(node("29", "28", "android.widget.LinearLayout", ":id/content_main_left_menu", "", false, 175, 0, 268, 720));
            nodes.add(node("30", "29", "android.widget.RadioGroup", ":id/menu_radio_group", "", false, 175, 0, 268, 720));
            JsonObject row = node("39", "30", "android.widget.RadioButton", "", "Voboost", false, 175, 1170, 268, 100);
            row.addProperty("clickable", true);
            if (walks > 0) { // walked into the menu viewport, and the input API accepts it
                row.add("bounds", bounds(175, 590, 268, 100)); row.add("clipped_bounds", bounds(175, 590, 268, 100));
                row.addProperty("actionable_candidate", true);
            } else { // below the fold: its own flags say visible, its clip is empty
                row.add("bounds", bounds(175, 1170, 268, 100)); row.add("clipped_bounds", bounds(175, 1170, 268, 0));
                row.addProperty("actionable_candidate", false);
            }
            nodes.add(row);
            nodes.add(node("45", "44", "android.widget.ScrollView", "", "", true, 485, 50, 1380, 670));
            nodes.add(node("44", "", "android.widget.LinearLayout", ":id/main_contentView", "", false, 485, 50, 1380, 670));
            if (!taps.isEmpty()) nodes.add(node("60", "44", "android.widget.TextView", ":id/tv_header_title", "Voboost version",
                    false, 485, 60, 1380, 60));
            slot.add("nodes", nodes);
        }
        private static JsonObject node(String id, String parent, String clazz, String resource, String text, boolean scrollable,
                int x, int y, int width, int height) {
            JsonObject node = new JsonObject();
            node.addProperty("id", id); node.addProperty("parent", parent); node.addProperty("window_id", "window");
            node.addProperty("resource_id", OWNER + resource); node.addProperty("package", OWNER); node.addProperty("class", clazz);
            node.addProperty("text", text); node.addProperty("visible", true); node.addProperty("enabled", true);
            node.addProperty("clickable", false); node.addProperty("scrollable", scrollable);
            node.add("bounds", bounds(x, y, width, height)); node.add("clipped_bounds", bounds(x, y, width, height));
            return node;
        }
        private static JsonObject bounds(int x, int y, int width, int height) {
            JsonObject bounds = new JsonObject();
            bounds.addProperty("x", x); bounds.addProperty("y", y); bounds.addProperty("width", width); bounds.addProperty("height", height);
            return bounds;
        }
    }

    /** A real driver over a fake attached-tree observer whose one read costs {@code readMs}. */
    private static final class SettingsHarness implements AutoCloseable {
        final String boot = "12345678-1234-1234-1234-123456789abc";
        final List<Integer> requestedMs = new java.util.ArrayList<>();
        final List<Duration> waits = new java.util.ArrayList<>();
        final InstallerDriver driver;
        private final ru.voboost.voyemu.OwnedSession owned;
        private final SettingsScene scene;

        SettingsHarness(Path directory, int readMs, Observer observer) throws Exception {
            this(directory, readMs, observer, null);
        }

        /** With a scene, {@code boot-observation} is answered by a fixture installer executable as well. */
        SettingsHarness(Path directory, int readMs, Observer observer, SettingsScene scene) throws Exception {
            this.scene = scene;
            String profile = "profile", sessionId = "a".repeat(32), owner = "b".repeat(32);
            Path machine = Files.createDirectory(directory.resolve("machine")).toRealPath();
            Files.writeString(machine.resolve("runtime.json"),
                    "{\"kind\":\"portable-guest-runtime\",\"profile\":\"profile\"}");
            Path binary = directory.resolve("installer-fixture");
            if (scene != null) {
                Path response = directory.resolve("boot-observation.json");
                Files.writeString(response, "{\"schemaVersion\":1,\"serial\":\"emulator-5554\",\"body\":"
                        + "\"bootCompleted=1\\nbootId=" + boot + "\\nenforcing=Enforcing\\noperation:\\n\"}\n");
                Files.writeString(binary, "#!/bin/sh\ncat '" + response + "'\n");
                assertTrue(binary.toFile().setExecutable(true));
            }
            var observations = new AtomicInteger();
            var client = new ru.voboost.voyemu.VoyemuClient((request, timeout) -> {
                JsonObject call = json(request);
                String operation = call.get("op").getAsString();
                if (scene != null && scene.handles(operation)) return reply(call, scene.apply(call));
                if (!"session.ui".equals(operation)) return reply(call, switch (operation) {
                    case "info" -> json("{\"api\":\"voyemu.test\",\"schema\":1}");
                    case "profile.get" -> json("{\"id\":\"profile\"}");
                    case "session.start" -> {
                        var started = json("{\"profile\":\"profile\",\"background\":true,\"session\":{\"id\":\"%s\",\"ownership_id\":\"%s\"}}"
                                .formatted(sessionId, owner));
                        started.addProperty("machine_seed", machine.toString());
                        yield started;
                    }
                    case "session.status" -> json("""
                            {"session_id":"%s","ok":true,"stopped":false,"android_pid":100,"qnx_pid":200,
                             "deliveries":{"android":{"serial":"emulator-5554","pid":100},"qnx":{"pid":200}}}
                            """.formatted(sessionId));
                    case "session.stop" -> json("""
                            {"session_id":"%s","accepted":true,"cleanup":{"verified":true,
                             "supervisor_endpoint_closed":true,"supervisor_lock_released":true}}
                            """.formatted(sessionId));
                    default -> throw new AssertionError("Unexpected emulator request: " + operation);
                });
                requestedMs.add(call.get("timeout_ms").getAsInt());
                waits.add(timeout);
                if (observer == Observer.HANG) return new ru.voboost.voyemu.VoyemuClient.ProcessResult(null, true, "", "");
                if (observer == Observer.PENDING) {
                    var rejected = new JsonObject();
                    rejected.addProperty("schema", 1);
                    rejected.add("request_id", call.get("request_id"));
                    rejected.addProperty("operation_id", "c".repeat(32));
                    rejected.addProperty("elapsed_ms", 0);
                    rejected.addProperty("ok", false);
                    rejected.add("error", json("""
                            {"code":"TREE_TIMEOUT","message":"TREE_TIMEOUT: observer control deadline elapsed",
                             "retryable":true,"outcome":"unknown"}
                            """));
                    return new ru.voboost.voyemu.VoyemuClient.ProcessResult(3, false, rejected.toString(), "");
                }
                // A read issued with less than it needs ends like a process killed at the transport wait.
                if (call.get("timeout_ms").getAsInt() < readMs) return new ru.voboost.voyemu.VoyemuClient.ProcessResult(null, true, "", "");
                JsonObject result = json("""
                        {"format":"voyemu.session.ui.v1","profile":"profile","session_id":"%s","atomic_ui_state":false,
                         "cluster":null,"complete":true,"status":"ready","multimedia":[
                          {"screen":"primary","status":"ok","complete":true,"source":"android.ui","nodes":[],"windows":[],
                           "boot_id":"%s","android_pid":100,"observer_pid":112,"source_instance":"observer-1","revision":"r1",
                           "observation_id":"observation-%d"},null]}
                        """.formatted(sessionId, boot, observations.incrementAndGet()));
                if (scene != null) scene.populate(result.getAsJsonArray("multimedia").get(0).getAsJsonObject());
                return reply(call, result);
            });
            owned = ru.voboost.voyemu.OwnedSession.start(client, profile, machine,
                    ru.voboost.tests.RunFiles.directory(directory.resolve("session")), false);
            driver = new InstallerDriver(binary,
                    ru.voboost.tests.RunFiles.directory(directory.resolve("evidence")),
                    client, owned, profile, "manifest", "version", "catalog");
            if (scene != null) driver.configureEmulatorDriver(binary);
        }

        private static ru.voboost.voyemu.VoyemuClient.ProcessResult reply(JsonObject call, JsonObject result) {
            JsonObject reply = new JsonObject();
            reply.addProperty("schema", 1);
            reply.add("request_id", call.get("request_id"));
            reply.addProperty("operation_id", "c".repeat(32));
            reply.addProperty("elapsed_ms", 0);
            reply.addProperty("ok", true);
            reply.add("result", result);
            return new ru.voboost.voyemu.VoyemuClient.ProcessResult(0, false, reply.toString(), "");
        }

        @Override public void close() throws Exception {
            if (owned != null) owned.close();
        }
    }

}
