package ru.voboost.tests.installer.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import ru.voboost.tests.AcceptancePlan;
import ru.voboost.tests.AcceptanceReport;
import ru.voboost.tests.CaseEvidence;
import ru.voboost.tests.GateStatus;
import ru.voboost.tests.HostProcess;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.AdbRelay;
import ru.voboost.voyemu.AdbTarget;
import ru.voboost.voyemu.OwnedSession;

/** Borrows exactly one existing device owner. This class cannot start or acquire a guest session. */
public final class GuiScenario {
    private GuiScenario() {}
    public record Evidence(Path connected, Path installed, Path reopened, Path startupMode, Path restored, Path removed,
            Path explicitDeviceSelection) {}
    public static Evidence execute(Path launcher, Path observer, Path app, InstallerDriver readOnly,
            ProductRun run, OwnedSession existingSession, Path work) throws Exception {
        requireOwner(run, existingSession);
        RunFiles.directory(work);
        requireDirectBackend(app, work);
        var catalog = RunFiles.read(app.resolve("Contents/Resources/agents.json"));
        readOnly.requireAbsent();
        JsonObject before = readOnly.status();
        String device = before.get("deviceSerial").getAsString();
        GuiApplication.validateDevice(device);
        long androidPid = readyAndroidPid(existingSession, device);
        JsonObject selection;
        try (var unavailable = AdbTarget.open(device)) {
            run.beginGui(work);
            selection = unavailableSelection(launcher, observer, app, readOnly, run, existingSession, work,
                    unavailable, device, before, androidPid);
        }
        Path connected, installed, reopened, startupMode, restored, removed;
        Path selectionProof = work.resolve("explicit-device-selection.json");
        try (GuiApplication first = GuiApplication.launch(launcher, observer, app, device, work.resolve("app-first"))) {
            GuiLifecycle route = new GuiLifecycle(first.gui(), readOnly, run, device, work.resolve("route-first"));
            connected = route.connect();
            selection.addProperty("matchingLaunch", first.receipt().toString());
            selection.addProperty("matchingConnection", connected.toString());
            RunFiles.write(selectionProof, selection);
            installed = route.install(); first.release();
        }
        try (GuiApplication second = GuiApplication.launch(launcher, observer, app, device, work.resolve("app-second"))) {
            GuiLifecycle route = new GuiLifecycle(second.gui(), readOnly, run, device, work.resolve("route-second"));
            reopened = route.management();
            startupMode = route.changeStartupMode(catalog);
            record("G03", startupMode, "Native startup selection persisted with the original live publisher and effective mode. The original selection was restored.");
            restored = route.restore(catalog, existingSession);
            record("G05", restored, "Native Restore cancelled without changes, then completed once. The observer confirmed a new healthy Android boot, retained settings and ready QNX.");
            removed = route.uninstall(); second.release();
        }
        readOnly.requireAbsent();
        JsonObject proof = new JsonObject();
        proof.addProperty("connected", connected.toString()); proof.addProperty("installed", installed.toString());
        proof.addProperty("reopened", reopened.toString()); proof.addProperty("removed", removed.toString());
        proof.addProperty("startupMode", startupMode.toString());
        proof.addProperty("restored", restored.toString());
        proof.addProperty("explicitDeviceSelection", selectionProof.toString());
        proof.addProperty("firstRelease", work.resolve("app-first/release-receipt.json").toString());
        proof.addProperty("secondRelease", work.resolve("app-second/release-receipt.json").toString());
        Path complete = work.resolve("completed.json"); RunFiles.write(complete, proof); run.completeGui(complete);
        return new Evidence(connected, installed, reopened, startupMode, restored, removed, selectionProof);
    }

    public static Path verifyAdbReconnect(Path launcher, Path observer, Path app, InstallerDriver readOnly,
            ProductRun run, OwnedSession session, Path work) throws Exception {
        requireOwner(run, session);
        RunFiles.directory(work);
        requireDirectBackend(app, work);
        readOnly.requireAbsent();
        JsonObject before = readOnly.status();
        String device = before.get("deviceSerial").getAsString();
        long pid = readyAndroidPid(session, device);
        String boot = readOnly.readyBootId();
        Path appWork = work.resolve("application");
        Path release = appWork.resolve("release-receipt.json");

        try (var relay = AdbRelay.open(device)) {
            run.beginGui(work);
            try (var application = GuiApplication.launch(launcher, observer, app, relay.serial(), appWork)) {
                var route = new GuiLifecycle(application.gui(), readOnly, run, device, work.resolve("connection"));
                Path result = work.resolve("reconnect.json");
                try {
                    route.openConnection();
                    MacGui.Observation connected = route.waitForConnected();
                    if (relay.disconnect() != 1) throw new IOException("ADB relay did not cut an established connection");
                    MacGui.Observation searching = route.waitForSearching();
                    requireSameStock(readOnly, session, before, device, pid, boot);

                    relay.reconnect();
                    MacGui.Observation reconnected = route.waitForConnected();
                    if (!route.connectedLabel(connected).equals(route.connectedLabel(reconnected))) {
                        throw new IOException("GUI presented a different vehicle after ADB reconnection");
                    }
                    requireSameStock(readOnly, session, before, device, pid, boot);

                    JsonObject proof = new JsonObject();
                    proof.addProperty("sessionId", session.session().id());
                    proof.addProperty("androidPid", pid);
                    proof.addProperty("bootId", boot);
                    proof.addProperty("device", device);
                    proof.addProperty("relay", relay.serial());
                    proof.add("stock", before);
                    proof.addProperty("launch", application.receipt().toString());
                    proof.addProperty("connected", connected.evidence().toString());
                    proof.addProperty("disconnected", searching.evidence().toString());
                    proof.addProperty("reconnected", reconnected.evidence().toString());
                    proof.addProperty("release", release.toString());
                    RunFiles.write(result, proof);
                } catch (Exception | Error failure) {
                    if (application.gui().pending() == null) {
                        try {
                            readOnly.requireAbsent();
                            application.release();
                            run.completeGui(release);
                        } catch (Exception cleanup) {
                            failure.addSuppressed(cleanup);
                        }
                    }
                    throw failure;
                }

                application.release();
                run.completeGui(result);
                return result;
            }
        }
    }

    public static Path verifyInstallAdbReconnect(Path launcher, Path observer, Path app, InstallerDriver readOnly,
            ProductRun run, OwnedSession session, Path work) throws Exception {
        requireOwner(run, session);
        RunFiles.directory(work);
        requireDirectBackend(app, work);
        readOnly.requireAbsent();
        String device = readOnly.status().get("deviceSerial").getAsString();
        long androidPid = readyAndroidPid(session, device);
        Path appWork = work.resolve("application");
        Path release = appWork.resolve("release-receipt.json");
        Path connected, installed;
        try (var relay = AdbRelay.open(device)) {
            run.beginGui(work);
            try (var application = GuiApplication.launch(launcher, observer, app, relay.serial(), appWork)) {
                try {
                    var route = new GuiLifecycle(application.gui(), readOnly, run, device, work.resolve("route"));
                    connected = route.connect();
                    installed = route.installAcrossAdbLoss(relay, application);
                } catch (Exception | Error failure) {
                    if (application.gui().pending() == null && run.pending() == null) {
                        try {
                            readOnly.requireAbsent();
                            application.release();
                            run.completeGui(release);
                        } catch (Exception cleanup) {
                            failure.addSuppressed(cleanup);
                        }
                    }
                    throw failure;
                }
                application.release();
            }
        }
        readOnly.uninstallNormally("gui-adb-reconnect-cleanup");
        readOnly.requireAbsent();
        JsonObject proof = new JsonObject();
        proof.addProperty("sessionId", session.session().id());
        proof.addProperty("androidPidBefore", androidPid);
        proof.addProperty("device", device);
        proof.addProperty("connected", connected.toString());
        proof.addProperty("install", installed.toString());
        proof.addProperty("release", release.toString());
        proof.add("stockAfterCleanup", readOnly.status());
        Path result = work.resolve("completed.json");
        RunFiles.write(result, proof);
        run.completeGui(result);
        return result;
    }

    private static void requireOwner(ProductRun run, OwnedSession session) throws IOException {
        if (run == null || session == null || !run.owns(session) || session.cleanupVerified() || run.pending() != null) {
            throw new IOException("BLOCKED: GUI recipes require the same live idle coordinator-owned session");
        }
    }

    private static void requireDirectBackend(Path app, Path work) throws Exception {
        var backend = HostProcess.run(work.resolve("adb-backend.log"),
                List.of(app.resolve("Contents/MacOS/voboost-installer").toString(), "--adb-backend"), 10_000);
        if (backend.exit() != 0 || !"direct".equals(backend.output().strip())) {
            throw new MacGui.Blocked("explicit device selection requires the packaged direct macOS ADB backend");
        }
    }

    private static void requireSameStock(InstallerDriver observer, OwnedSession session, JsonObject before,
            String serial, long pid, String boot) throws Exception {
        observer.requireAbsent();
        if (!before.equals(observer.status()) || pid != readyAndroidPid(session, serial)
                || !boot.equals(observer.readyBootId())) {
            throw new IOException("ADB relay changed the independently observed stock device or Android boot");
        }
    }

    private static JsonObject unavailableSelection(Path launcher, Path observer, Path app, InstallerDriver readOnly,
            ProductRun run, OwnedSession session, Path work, AdbTarget unavailable, String device,
            JsonObject before, long androidPid) throws Exception {
        Path appWork = work.resolve("app-unavailable-target");
        JsonObject proof = new JsonObject();
        proof.addProperty("schemaVersion", 1);
        proof.addProperty("sessionId", session.session().id());
        proof.addProperty("androidPid", androidPid);
        proof.addProperty("matchingSerial", device);
        proof.addProperty("unavailableSerial", unavailable.serial());
        proof.addProperty("unavailableAdbPort", unavailable.adbPort());
        proof.add("beforeUnavailableLaunch", before);
        try (GuiApplication negative = GuiApplication.launch(launcher, observer, app, unavailable.serial(), appWork)) {
            try {
                unavailable.requireConnectionAttempt();
                proof.addProperty("unavailableLaunch", negative.receipt().toString());
                proof.addProperty("observedAdbCommand", "CNXN");
                RunFiles.write(work.resolve("unavailable-device-transport.json"), proof);
                GuiLifecycle route = new GuiLifecycle(negative.gui(), readOnly, run, unavailable.serial(),
                        work.resolve("route-unavailable-target"));
                JsonArray observations = new JsonArray();
                route.requireUnavailableTarget().forEach(path -> observations.add(path.toString()));
                proof.add("unavailableConnectionObservations", observations);
                readOnly.requireAbsent();
                JsonObject after = readOnly.status();
                if (!before.equals(after) || androidPid != readyAndroidPid(session, device)) {
                    throw new IOException("unavailable explicit target changed the live owned device or absent product state");
                }
                proof.add("whileUnavailableAppOpen", after);
            } catch (Exception | Error failure) {
                if (negative.gui().pending() == null) {
                    try {
                        negative.release();
                        readOnly.requireAbsent();
                        run.completeGui(appWork.resolve("release-receipt.json"));
                    } catch (Exception cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                }
                throw failure;
            }
            negative.release();
            proof.addProperty("unavailableRelease", appWork.resolve("release-receipt.json").toString());
        }
        return proof;
    }

    private static long readyAndroidPid(OwnedSession session, String serial) throws Exception {
        JsonObject ready = session.verifyAndroidReady();
        JsonObject android = ready.getAsJsonObject("deliveries").getAsJsonObject("android");
        long pid = ready.get("android_pid").getAsLong();
        if (pid < 1 || pid != android.get("pid").getAsLong() || !serial.equals(android.get("serial").getAsString())) {
            throw new IOException("packaged installer and Voyemu Android device identities differ");
        }
        return pid;
    }

    private static void record(String id, Path evidence, String reason) throws IOException {
        CaseEvidence.record(new AcceptancePlan.Key(id, "product"),
                new AcceptanceReport.Result(GateStatus.PASS, reason, List.of(evidence)));
    }
}
