package ru.voboost.tests.installer.gui;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.agents.AgentSettings;
import ru.voboost.tests.agents.RuntimeObservation;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.AdbRelay;
import ru.voboost.voyemu.OwnedSession;

/** Genuine native UI recipes. Backend access here is exclusively independent readback. */
public final class GuiLifecycle {
    private record Text(String welcome, String connection, String next, String connected, String install,
                        String installed, String finish, String management, String uninstall, String cancel,
                        String removalTitle, String removalBody, String searching) {}
    private static final Text EN = new Text("Continue", "Connect to the vehicle", "Next", "Connected: ",
        "Start Installation", "Installation complete.", "Finish", "Voboost Management", "Uninstall", "Cancel",
        "Uninstall Voboost?", "Voboost and the changes it made will be removed. Keep the cable connected until removal finishes.",
        "Searching for the vehicle…");
    private static final Text RU = new Text("Продолжить", "Подключение к автомобилю", "Далее", "Подключено: ",
        "Начать установку", "Установка завершена.", "Завершить", "Управление Voboost", "Удалить", "Отмена",
        "Удалить Voboost?", "Voboost и внесённые им изменения будут удалены. Не отключайте кабель до завершения удаления.",
        "Ищем автомобиль…");
    private record ManagementText(String mode, String interfaceMode, String hiddenMode, String noneMode,
            String applyMode, String modeSaved, String restore, String restoreTitle, String restoreBody, String restored) {
        String modeName(String value) {
            return switch (value) {
                case "interface" -> interfaceMode;
                case "hidden" -> hiddenMode;
                case "none" -> noneMode;
                default -> throw new IllegalArgumentException("Unknown startup mode");
            };
        }
    }
    private static final ManagementText MANAGEMENT_EN = new ManagementText("Startup mode",
        "With the Voboost tab", "Without the Voboost tab", "Do not start", "Apply mode",
        "Startup mode saved for the next vehicle start.", "Restore", "Restore Voboost?",
        "The current stock firmware will be used as the starting point when restoring or removing Voboost. Continue only after the firmware update is complete.",
        "Voboost restored.");
    private static final ManagementText MANAGEMENT_RU = new ManagementText("Режим запуска",
        "С вкладкой Voboost", "Без вкладки Voboost", "Не запускать", "Применить режим",
        "Режим запуска сохранён для следующего запуска машины.", "Восстановить", "Восстановить Voboost?",
        "Текущая штатная прошивка станет исходным состоянием для восстановления и удаления Voboost. Продолжайте только после завершения обновления прошивки автомобиля.",
        "Voboost восстановлен.");
    private final MacGui gui;
    private final InstallerDriver observer;
    private final ProductRun run;
    private final String device;
    private final Path work;
    private Text text;
    private int sequence;

    public GuiLifecycle(MacGui gui, InstallerDriver readOnlyObserver, ProductRun run, String device, Path work) throws IOException {
        GuiApplication.validateDevice(device);
        this.gui = gui; observer = readOnlyObserver; this.run = run; this.device = device; this.work = RunFiles.directory(work);
    }
    private MacGui.Observation waitFor(Predicate<MacGui.Observation> expected, Duration timeout) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        do {
            MacGui.Observation observation = gui.observe();
            if (expected.test(observation)) return observation;
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("native GUI observation interrupted");
            Thread.sleep(200);
        } while (System.nanoTime() < deadline);
        throw new IOException("native GUI expected state deadline expired; no action replay authorized");
    }
    private MacGui.Action pressOnce(MacGui.Target target) throws Exception {
        try { return gui.press(target); }
        catch (MacGui.Unknown unknown) {
            MacGui.Action action = gui.pending();
            if (action == null) throw unknown;
            return action;
        }
    }

    private MacGui.Observation press(MacGui.Target target, Predicate<MacGui.Observation> expected, Duration timeout) throws Exception {
        MacGui.Action action = pressOnce(target);
        MacGui.Observation after = waitFor(expected, timeout);
        action.confirm(after, expected);
        return after;
    }
    private JsonObject status() throws Exception {
        JsonObject value = observer.status();
        if (!device.equals(value.get("deviceSerial").getAsString())) throw new IOException("GUI/readback device differs");
        return value;
    }
    private Path proof(String name, MacGui.Observation ui, JsonObject readback) throws IOException {
        Path file = work.resolve(String.format(java.util.Locale.ROOT, "%03d-%s.json", ++sequence, name));
        JsonObject value = new JsonObject(); value.addProperty("schemaVersion", 1); value.addProperty("device", device);
        value.addProperty("nativeObservation", ui.evidence().toString()); value.add("independentReadback", readback);
        RunFiles.write(file, value); return file;
    }
    void openConnection() throws Exception {
        MacGui.Observation welcome = waitFor(ui -> ui.enabled("AXButton", EN.welcome) || ui.enabled("AXButton", RU.welcome), Duration.ofSeconds(60));
        boolean english = welcome.enabled("AXButton", EN.welcome), russian = welcome.enabled("AXButton", RU.welcome);
        if (english == russian) throw new IOException("native GUI language is ambiguous"); text = english ? EN : RU;
        MacGui.Observation connecting = press(welcome.target("AXButton", text.welcome),
                ui -> ui.visible(text.connection), Duration.ofSeconds(30));
        if (connecting.visible("I have read the MIT license") || connecting.visible("Я ознакомился с лицензией MIT")) {
            throw new IOException("The connection screen requires an obsolete license acknowledgement");
        }
    }
    private boolean searching(MacGui.Observation ui) {
        return ui.visible(text.connection) && ui.visible(text.searching)
                && ui.disabled("AXButton", text.next) && !ui.visible(text.install);
    }
    /** An explicitly selected endpoint without an authorized device must keep the wizard fenced. */
    List<Path> requireUnavailableTarget() throws Exception {
        openConnection();
        MacGui.Observation first = waitForSearching();
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        MacGui.Observation current;
        do {
            Thread.sleep(200);
            current = gui.observe();
            if (!searching(current)) throw new IOException("unavailable explicit target did not remain blocked");
        } while (System.nanoTime() < deadline);
        return List.of(first.evidence(), current.evidence());
    }
    MacGui.Observation waitForSearching() throws Exception {
        return waitFor(this::searching, Duration.ofSeconds(20));
    }

    MacGui.Observation waitForConnected() throws Exception {
        MacGui.Observation connection = waitFor(ui -> {
            try { return ui.enabled("AXButton", text.next) && !ui.uniqueTextStarting(text.connected).isBlank(); }
            catch (IOException unavailable) { return false; }
        }, Duration.ofSeconds(90));
        connectedLabel(connection);
        return connection;
    }

    String connectedLabel(MacGui.Observation connection) throws IOException {
        String label = connection.uniqueTextStarting(text.connected);
        if (label.length() > 256) throw new IOException("native connected device label exceeds bound");
        return label;
    }

    /** G01: direct transition from Welcome to Connection, with no installation before explicit start. */
    public Path connect() throws Exception {
        observer.requireAbsent(); JsonObject before = status();
        openConnection();
        MacGui.Observation connection = waitForConnected();
        press(connection.target("AXButton", text.next), ui -> ui.enabled("AXButton", text.install), Duration.ofSeconds(30));
        observer.requireAbsent(); JsonObject after = status();
        if (!before.equals(after)) throw new IOException("GUI connection changed installed state before installation");
        return proof("G01-connected", connection, after);
    }
    /** G02 install portion; the owning runner must additionally reopen the genuine app and verify management. */
    public Path install() throws Exception {
        return install(null, null);
    }

    Path installAcrossAdbLoss(AdbRelay relay, GuiApplication application) throws Exception {
        if (application.gui() != gui) throw new IOException("ADB cut requires this owned installer app");
        return install(relay, application);
    }

    private Path install(AdbRelay relay, GuiApplication application) throws Exception {
        if (text == null) throw new IOException("G01 connection required before installation");
        observer.requireAbsent();
        var experiment = relay == null ? null : observer.guiInstallAdb();
        MacGui.Observation ready = waitFor(ui -> ui.enabled("AXButton", text.install), Duration.ofSeconds(30));
        JsonObject input = new JsonObject();
        input.addProperty("executor", "native-gui");
        input.addProperty("device", device);
        input.addProperty("phase", experiment == null ? "gui-install" : "gui-install-adb-transport-loss");
        try (ProductRun.Operation operation = run.reserve(ProductRun.Kind.INSTALL, input)) {
            if (experiment != null) operation.observePriorBoot(experiment.initialBoot());
            operation.dispatch();
            MacGui.Action start = pressOnce(ready.target("AXButton", text.install));
            Path cut = experiment == null ? null : experiment.cut(relay, application::runningPid);

            Predicate<MacGui.Observation> installed = ui -> ui.visible(text.installed) && ui.enabled("AXButton", text.next);
            MacGui.Observation completed = waitFor(installed, Duration.ofMinutes(10));
            start.confirm(completed, installed);

            Path terminal = null;
            if (experiment == null) {
                observer.requireHealthy();
            } else {
                terminal = experiment.requireComplete();
            }
            JsonObject readback = status();
            Path installedWindow = experiment == null ? proof("G02-installed", completed, readback) : null;
            MacGui.Observation finish = press(completed.target("AXButton", text.next),
                    ui -> ui.enabled("AXButton", text.finish), Duration.ofSeconds(30));
            if (installedWindow != null) {
                operation.complete(installedWindow, completed.evidence(), finish.evidence());
                return installedWindow;
            }

            JsonObject proof = new JsonObject();
            proof.addProperty("application", application.receipt().toString());
            proof.addProperty("pid", application.runningPid());
            proof.addProperty("cut", cut.toString());
            proof.addProperty("terminal", terminal.toString());
            proof.addProperty("completedWindow", completed.evidence().toString());
            proof.addProperty("finishWindow", finish.evidence().toString());
            proof.add("status", readback);
            Path evidence = work.resolve("install-adb-reconnect.json");
            RunFiles.write(evidence, proof);
            operation.complete(evidence, completed.evidence(), finish.evidence(), cut, terminal);
            return evidence;
        }
    }

    public Path management() throws Exception {
        MacGui.Observation state = waitFor(ui -> ui.visible(EN.management) || ui.visible(RU.management), Duration.ofSeconds(90));
        text = state.visible(EN.management) ? EN : RU;
        if (!state.visible(device) || !state.enabled("AXButton", text.uninstall)) throw new IOException("reopened native management device/actions differ");
        observer.requireHealthy(); return proof("G02-reopened-management", state, status());
    }
    private static String boot(RuntimeObservation runtime) {
        return runtime.runtime().getAsJsonObject("publisher").get("bootId").getAsString();
    }
    private RuntimeObservation runtime(JsonObject status) throws Exception {
        return observer.observeRuntime(status.get("activeGeneration").getAsString());
    }
    /** G03: exercise the real desktop control twice, retaining the publisher and original selection. */
    public Path changeStartupMode(JsonObject catalog) throws Exception {
        if (text == null) throw new IOException("Reopened management is required");
        String original = runtime(status()).startup();
        String changed = "interface".equals(original) ? "hidden" : "interface";
        Path saved = selectStartupMode(catalog, changed);
        Path restored = selectStartupMode(catalog, original);
        JsonObject evidence = new JsonObject();
        evidence.addProperty("changed", saved.toString());
        evidence.addProperty("restored", restored.toString());
        Path file = work.resolve("G03-completed.json");
        RunFiles.write(file, evidence);
        return file;
    }
    private Path selectStartupMode(JsonObject catalog, String mode) throws Exception {
        ManagementText labels = text == EN ? MANAGEMENT_EN : MANAGEMENT_RU;
        Set<String> triggerRoles = Set.of("AXButton", "AXPopUpButton");
        JsonObject initial = status();
        RuntimeObservation before = runtime(initial);
        if (mode.equals(before.startup()) || !before.startup().equals(initial.get("startupMode").getAsString())) {
            throw new IOException("A different and independently verified startup selection is required");
        }
        MacGui.Observation ready = waitFor(ui -> ui.visible(text.management) && ui.enabled("AXButton", text.uninstall)
                && !ui.enabled("AXButton", labels.applyMode) && !ui.visible(labels.modeSaved), Duration.ofSeconds(30));
        String option = labels.modeName(mode);
        MacGui.Observation menu = press(ready.target(triggerRoles, labels.mode),
                ui -> ui.enabled("AXMenuItem", option), Duration.ofSeconds(30));
        MacGui.Observation draft = press(menu.target("AXMenuItem", option),
                ui -> ui.visible(text.management) && ui.enabled("AXButton", labels.applyMode)
                        && !ui.enabled("AXMenuItem", option), Duration.ofSeconds(30));
        if (!before.startup().equals(runtime(status()).startup())) {
            throw new IOException("Editing the draft changed startup mode before the Apply action");
        }
        JsonObject input = new JsonObject();
        input.addProperty("executor", "native-gui"); input.addProperty("device", device);
        input.addProperty("phase", "gui-startup-mode"); input.addProperty("mode", mode);
        try (ProductRun.Operation operation = run.reserve(ProductRun.Kind.CONFIGURE, input)) {
            operation.observePriorBoot(boot(before));
            operation.dispatch();
            MacGui.Observation saved = press(draft.target("AXButton", labels.applyMode),
                    ui -> ui.visible(labels.modeSaved) && ui.enabled("AXButton", text.uninstall), Duration.ofSeconds(45));
            observer.requireHealthy();
            JsonObject status = status();
            RuntimeObservation after = runtime(status);
            after.requireDeferredFrom(before);
            if (!mode.equals(after.startup()) || !mode.equals(status.get("startupMode").getAsString())
                    || !AgentSettings.snapshot(catalog, before).equals(AgentSettings.snapshot(catalog, after))) {
                throw new IOException("GUI startup mode did not persist or changed the selected agents");
            }
            status.addProperty("publisher", after.publisher());
            status.addProperty("runningStartupMode", after.runningStartup());
            Path file = proof("G03-mode-" + mode, saved, status);
            operation.complete(file, ready.evidence(), menu.evidence(), draft.evidence());
            return file;
        }
    }
    private MacGui.Observation dialog(String action, String title, String message) throws Exception {
        MacGui.Observation management = waitFor(ui -> ui.visible(text.management) && ui.enabled("AXButton", action), Duration.ofSeconds(30));
        return press(management.target("AXButton", action), ui -> ui.visible(title) && ui.visible(message)
                && ui.enabled("AXButton", text.cancel), Duration.ofSeconds(30));
    }
    /** G05: actual dialog cancellation, one confirmed restore, and independent Android and Cluster readback. */
    public Path restore(JsonObject catalog, OwnedSession session) throws Exception {
        if (text == null) throw new IOException("Reopened management is required");
        ManagementText labels = text == EN ? MANAGEMENT_EN : MANAGEMENT_RU;
        observer.requireHealthy();
        JsonObject priorStatus = status();
        RuntimeObservation before = runtime(priorStatus);
        JsonObject settings = AgentSettings.snapshot(catalog, before);
        MacGui.Observation offered = dialog(labels.restore, labels.restoreTitle, labels.restoreBody);
        MacGui.Observation cancelled = press(offered.dialogTarget(labels.restoreTitle, labels.restoreBody, text.cancel, text.cancel),
                ui -> ui.visible(text.management) && !ui.visible(labels.restoreTitle), Duration.ofSeconds(30));
        JsonObject unchanged = status();
        RuntimeObservation cancelledRuntime = runtime(unchanged);
        cancelledRuntime.requireDeferredFrom(before);
        if (!priorStatus.equals(unchanged) || !settings.equals(AgentSettings.snapshot(catalog, cancelledRuntime))
                || !before.startup().equals(cancelledRuntime.startup())) {
            throw new IOException("GUI restore cancellation changed product state");
        }
        Path cancellation = proof("G05-cancelled", cancelled, unchanged);
        MacGui.Observation confirmed = dialog(labels.restore, labels.restoreTitle, labels.restoreBody);
        JsonObject input = new JsonObject();
        input.addProperty("executor", "native-gui"); input.addProperty("device", device); input.addProperty("phase", "gui-restore");
        try (ProductRun.Operation operation = run.reserve(ProductRun.Kind.RESTORE, input)) {
            operation.observePriorBoot(boot(before));
            operation.dispatch();
            MacGui.Observation completed = press(confirmed.dialogTarget(labels.restoreTitle, labels.restoreBody, labels.restore, text.cancel),
                    ui -> ui.visible(labels.restored) && ui.enabled("AXButton", text.uninstall), Duration.ofMinutes(10));
            observer.requireHealthy();
            JsonObject current = status();
            RuntimeObservation after = runtime(current);
            JsonObject terminal = current.getAsJsonObject("lastOperation");
            if (terminal == null || !"restore".equals(terminal.get("operation").getAsString())
                    || !"complete".equals(terminal.get("outcome").getAsString())
                    || !"restore-complete".equals(terminal.get("phase").getAsString())
                    || boot(before).equals(boot(after)) || !settings.equals(AgentSettings.snapshot(catalog, after))
                    || !before.startup().equals(after.startup())) {
                throw new IOException("GUI restore lacks a fresh successful terminal or preserved settings");
            }
            session.verifyQnxDelivery();
            current.addProperty("priorBootId", boot(before));
            current.addProperty("bootId", boot(after));
            current.add("savedAgentConfiguration", settings);
            current.addProperty("qnxDelivery", "ready");
            current.addProperty("cancelled", cancellation.toString());
            Path file = proof("G05-restored", completed, current);
            operation.complete(file, cancellation, offered.evidence(), confirmed.evidence());
            return file;
        }
    }
    /** G06: actual cancel, unchanged healthy readback, then one GUI confirmation and independent absence. */
    public Path uninstall() throws Exception {
        if (text == null) throw new IOException("reopened management required");
        observer.requireHealthy(); JsonObject before = status();
        MacGui.Observation dialog = dialog(text.uninstall, text.removalTitle, text.removalBody);
        MacGui.Observation canceled = press(dialog.dialogTarget(text.removalTitle, text.removalBody, text.cancel, text.cancel),
            ui -> ui.visible(text.management) && !ui.visible(text.removalTitle), Duration.ofSeconds(30));
        observer.requireHealthy(); JsonObject unchanged = status();
        for (String field : List.of("deviceSerial", "installedVersion", "contentRelation", "activeGeneration", "startupMode", "health", "daemonStatus"))
            if (!before.has(field) || !before.get(field).equals(unchanged.get(field))) throw new IOException("GUI uninstall cancel changed " + field);
        Path canceledProof = proof("G06-canceled", canceled, unchanged);
        MacGui.Observation confirmation = dialog(text.uninstall, text.removalTitle, text.removalBody);
        JsonObject input = new JsonObject(); input.addProperty("executor", "native-gui"); input.addProperty("device", device); input.addProperty("phase", "gui-uninstall");
        try (ProductRun.Operation operation = run.reserve(ProductRun.Kind.UNINSTALL, input)) {
            operation.dispatch();
            MacGui.Observation absent = press(confirmation.dialogTarget(text.removalTitle, text.removalBody, text.uninstall, text.cancel),
                ui -> ui.enabled("AXButton", text.welcome) && !ui.visible(text.management), Duration.ofMinutes(10));
            observer.requireAbsent(); Path evidence = proof("G06-removed", absent, status());
            operation.complete(canceledProof, evidence, absent.evidence()); return evidence;
        }
    }
}
