package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ru.voboost.tests.RunFiles;

class StockOemWindowsObservationTest {
    private static final String SESSION = "0a6c4ec3c947d46aca4f3fa036347097";
    private static final String BOOT = "4acbab2b-3bf0-41bf-806a-2d404767d214";
    private static final String MACHINE = "/machines/stock-free-a9";
    private static final int PID = 5109;
    private static final VoyemuClient.Session OWNER = new VoyemuClient.Session(SESSION, SESSION);
    private static final StockOemWindows.Identity IDENTITY =
            new StockOemWindows.Identity(SESSION, MACHINE, "emulator-5574", PID, BOOT);

    @Test void theStockQualificationIsOptInAndUsesTheInstallerObservationLane() throws Exception {
        var plan = EmulatorRun.select("stock-oem-windows", null);
        assertTrue(plan.stockOemWindows());
        assertTrue(plan.needsCandidate());
        assertEquals(1, plan.forRole("installer").size());
        assertEquals(0, plan.forRole("agents").size());
        assertFalse(EmulatorRun.select("all", null).stockObservation());
        var baseline = EmulatorRun.select("stock-machine-baseline", null);
        assertTrue(baseline.stockObservation());
        assertEquals(1, baseline.forRole("installer").size());
        assertEquals(0, baseline.forRole("agents").size());
    }

    @Test void stockObservationCannotReconnectOrRemoveTheProduct() {
        var previous = new java.util.HashMap<String, String>();
        for (String key : List.of("emulatorSuite", "emulatorDryRun", "emulatorTests", "checkRun", "prepareExisting"))
            previous.put(key, System.getProperty(key));
        try {
            System.clearProperty("emulatorDryRun");
            System.clearProperty("emulatorTests");
            System.clearProperty("checkRun");
            for (String suite : List.of("stock-oem-windows", "stock-machine-baseline")) {
                System.setProperty("emulatorSuite", suite);
                System.setProperty("prepareExisting", "require-absent");
                assertTrue(assertThrows(IOException.class, () -> EmulatorRun.main(new String[]{"reconcile"}))
                        .getMessage().contains("requires a new emulatorCheck"));
                System.setProperty("checkRun", "check-1");
                assertTrue(assertThrows(IOException.class, () -> EmulatorRun.main(new String[]{"check"}))
                        .getMessage().contains("requires a new emulatorCheck"));
                System.clearProperty("checkRun");
                System.setProperty("prepareExisting", "uninstall");
                assertTrue(assertThrows(IOException.class, () -> EmulatorRun.main(new String[]{"check"}))
                        .getMessage().contains("already absent Android product"));
            }
        } finally {
            previous.forEach((key, value) -> {
                if (value == null) System.clearProperty(key);
                else System.setProperty(key, value);
            });
        }
    }

    @Test void anOrdinaryRetestCannotClaimAStockObservation() {
        JsonObject report = new JsonObject();
        assertDoesNotThrow(() -> EmulatorRun.requireReusableCheck(report));
        report.addProperty("stockObservation", true);
        assertThrows(IOException.class, () -> EmulatorRun.requireReusableCheck(report));
    }

    @Test void requiresAnOwnedBootAndTheActualAndroidEndpoint() throws Exception {
        var status = RunFiles.parse("""
            {"ok":true,"stopped":false,"session_id":"%s","machine_seed":"%s","android_pid":%d,
             "deliveries":{"android":{"pid":%d,"serial":"emulator-5574"}}}
            """.formatted(SESSION, MACHINE, PID, PID));
        var system = RunFiles.parse("""
            {"status":"partial","boot_id":"%s","value":{"boot_id":"%s","owned_android_pid":%d}}
            """.formatted(BOOT, BOOT, PID));
        Path machine = Path.of(MACHINE);
        assertEquals(IDENTITY, StockOemWindows.identity(OWNER, machine, status, system));
        assertThrows(IOException.class, () -> StockOemWindows.identity(VoyemuClient.Session.attached(SESSION),
                machine, status, system));
        system.getAsJsonObject("value").addProperty("owned_android_pid", PID + 1);
        assertThrows(IOException.class, () -> StockOemWindows.identity(OWNER, machine, status, system));
    }

    private enum SystemRead { STARTING, CHANGED_ENDPOINT, MALFORMED, UNAVAILABLE }

    @ParameterizedTest
    @EnumSource(SystemRead.class)
    void qualifiesOnlySameEndpointAfterTheDiagnosticProviderStarts(SystemRead sample, @TempDir Path root)
            throws Exception {
        Path machine = Files.createDirectory(root.resolve("machine")).toRealPath();
        Files.writeString(machine.resolve("runtime.json"),
                "{\"kind\":\"portable-guest-runtime\",\"profile\":\"" + StockOemWindows.PROFILE + "\"}");
        Path evidence = RunFiles.directory(root.resolve("evidence"));
        var requests = new ArrayList<String>();
        var client = new VoyemuClient((bytes, timeout) -> {
            var request = RunFiles.parse(bytes);
            String operation = request.get("op").getAsString();
            requests.add(operation);
            long reads = requests.stream().filter("multimedia.system"::equals).count();
            int pid = sample == SystemRead.CHANGED_ENDPOINT && reads > 0 ? PID + 1 : PID;
            JsonObject result = switch (operation) {
                case "info" -> RunFiles.parse("{\"api\":\"voyemu.test\",\"schema\":1}");
                case "profile.get" -> RunFiles.parse("{\"id\":\"" + StockOemWindows.PROFILE + "\"}");
                case "session.start" -> RunFiles.parse("""
                    {"profile":"%s","machine_seed":"%s","background":true,"session":%s}
                    """.formatted(StockOemWindows.PROFILE, machine, OWNER.json()));
                case "session.status" -> RunFiles.parse("""
                    {"ok":true,"stopped":false,"session_id":"%s","machine_seed":"%s","android_pid":%d,
                     "deliveries":{"android":{"pid":%d,"serial":"emulator-5574"}}}
                    """.formatted(SESSION, machine, pid, pid));
                case "multimedia.system" -> {
                    if (reads > 1 && sample != SystemRead.UNAVAILABLE) {
                        yield RunFiles.parse("""
                            {"status":"partial","boot_id":"%s","value":{"boot_id":"%s","owned_android_pid":%d}}
                            """.formatted(BOOT, BOOT, PID));
                    }
                    var pending = RunFiles.parse("""
                        {"boot_id":"","coverage":{"continuous":false,"gap":true},
                         "host_interval":{"clock":"host.steady","start_ms":"107856894","end_ms":"107856894"},
                         "revision":"","source_instance":"","status":"unavailable","value":null}
                        """);
                    if (sample == SystemRead.MALFORMED) pending.addProperty("boot_id", BOOT);
                    yield pending;
                }
                case "session.stop" -> RunFiles.parse("""
                    {"session_id":"%s","accepted":true,"cleanup":{"verified":true,
                     "supervisor_endpoint_closed":true,"supervisor_lock_released":true}}
                    """.formatted(SESSION));
                default -> throw new AssertionError(operation);
            };
            return new VoyemuClient.ProcessResult(0, false, OwnedSessionTest.envelope(request, result).toString(), "");
        });
        try (var owned = OwnedSession.start(client, StockOemWindows.PROFILE, machine, evidence, false)) {
            if (sample == SystemRead.STARTING) {
                assertEquals(new StockOemWindows.Identity(SESSION, machine.toString(), "emulator-5574", PID, BOOT),
                        StockOemWindows.identity(owned, machine));
            } else {
                var failure = assertThrows(IOException.class, () -> StockOemWindows.identity(owned, machine));
                String expected = switch (sample) {
                    case CHANGED_ENDPOINT -> "crossed the owned Android boot or endpoint";
                    case MALFORMED -> "stock observation lacks value";
                    case UNAVAILABLE -> "Android system observation remained unavailable";
                    default -> throw new AssertionError(sample);
                };
                assertTrue(failure.getMessage().contains(expected), failure.getMessage());
            }
        }
        long reads = requests.stream().filter("multimedia.system"::equals).count();
        assertEquals(switch (sample) {
            case STARTING -> 2;
            case CHANGED_ENDPOINT, MALFORMED -> 1;
            case UNAVAILABLE -> 4;
        }, reads);
        assertEquals(List.of("session.start", "session.stop"), requests.stream()
                .filter(operation -> !List.of("info", "profile.get", "session.status", "multimedia.system")
                        .contains(operation)).toList());
    }

    @Test void qualifiesVisibleTargetsForAllThreeOemWindows() throws Exception {
        for (var app : StockOemWindows.App.values()) {
            var tree = snapshot(app);
            assertEquals(app, StockOemWindows.foreground(tree, IDENTITY));
            assertEquals(app.resource(), StockOemWindows.requireTarget(tree, OWNER, app)
                    .getAsJsonObject("target").get("resource_id").getAsString());
        }
    }

    @Test void refusesIncompleteForeignOrWrongDisplayObservations() throws Exception {
        var partial = snapshot(StockOemWindows.App.SETTINGS);
        primary(partial).addProperty("status", "partial");
        primary(partial).addProperty("complete", false);
        assertThrows(IOException.class, () -> StockOemWindows.foreground(partial, IDENTITY));
        var rebooted = snapshot(StockOemWindows.App.SETTINGS);
        rebooted.addProperty("boot_id", "1acbab2b-3bf0-41bf-806a-2d404767d214");
        assertThrows(IOException.class, () -> StockOemWindows.foreground(rebooted, IDENTITY));
        var movedDisplay = snapshot(StockOemWindows.App.VEHICLE_SETTINGS);
        primary(movedDisplay).addProperty("sdk_display_id", 1);
        assertThrows(IOException.class, () -> StockOemWindows.foreground(movedDisplay, IDENTITY));
    }

    @Test void refusesSystemFocusAndKnownOcclusionInAnOtherwiseCompleteTree() throws Exception {
        var tree = snapshot(StockOemWindows.App.SETTINGS);
        var blocker = RunFiles.parse("""
            {"id":99,"type":3,"layer":9,"package":"android","title":"Crash dialog",
             "active":true,"input_focused":true,"bounds":{"x":180,"y":60,"width":280,"height":100}}
            """);
        primary(tree).getAsJsonArray("windows").add(blocker);
        assertThrows(IOException.class, () -> StockOemWindows.foreground(tree, IDENTITY));
        blocker.addProperty("active", false);
        blocker.addProperty("input_focused", false);
        assertEquals(StockOemWindows.App.SETTINGS, StockOemWindows.foreground(tree, IDENTITY));
        assertThrows(IOException.class, () -> StockOemWindows.requireTarget(tree, OWNER, StockOemWindows.App.SETTINGS));
    }

    @Test void refusesAReadOnlyOrForeignObservationEvenAfterAcceptedLaunch() throws Exception {
        var launch = RunFiles.parse("""
            {"accepted":true,"ok":true,"screen":"primary","display_id":0,
             "session_id":"%s","machine_seed":"%s","android_pid":%d,"boot_id":"%s",
             "package":"com.qinggan.app.setting","component":"com.qinggan.app.setting/MainActivity"}
            """.formatted(SESSION, MACHINE, PID, BOOT));
        StockOemWindows.requireLaunch(launch, IDENTITY, StockOemWindows.App.SETTINGS);
        launch.addProperty("machine_seed", "/machines/another-a9");
        assertThrows(IOException.class, () -> StockOemWindows.requireLaunch(launch, IDENTITY, StockOemWindows.App.SETTINGS));
        var previousWindow = snapshot(StockOemWindows.App.LAUNCHER);
        assertEquals(StockOemWindows.App.LAUNCHER, StockOemWindows.foreground(previousWindow, IDENTITY));
        assertThrows(IOException.class, () -> StockOemWindows.requireTarget(previousWindow, OWNER, StockOemWindows.App.SETTINGS));
    }

    @Test void observesTheBootLauncherWithoutRelaunchingOrContinuingAfterRejection(@TempDir Path root)
            throws Exception {
        Path machine = Files.createDirectory(root.resolve("machine")).toRealPath();
        Files.writeString(machine.resolve("runtime.json"),
                "{\"kind\":\"portable-guest-runtime\",\"profile\":\"" + StockOemWindows.PROFILE + "\"}");
        Path evidence = Files.createDirectory(root.resolve("evidence"));
        List<String> requests = new ArrayList<>();
        var client = new VoyemuClient((bytes, timeout) -> {
            JsonObject request = RunFiles.parse(bytes);
            String operation = request.get("op").getAsString();
            requests.add(operation);
            JsonObject result = switch (operation) {
                case "info" -> RunFiles.parse("{\"api\":\"voyemu.test\",\"schema\":1}");
                case "profile.get" -> RunFiles.parse("{\"id\":\"" + StockOemWindows.PROFILE + "\"}");
                case "session.start" -> RunFiles.parse("""
                    {"profile":"%s","machine_seed":"%s","background":true,"session":%s}
                    """.formatted(StockOemWindows.PROFILE, machine, OWNER.json()));
                case "session.status" -> RunFiles.parse("{\"session_id\":\"" + SESSION + "\"}");
                case "multimedia.launch" -> throw new AssertionError(
                        "The boot Launcher has two advertised activities and needs no launch");
                case "session.ui" -> RunFiles.parse("""
                    {"format":"voyemu.session.ui.v1","profile":"%s","session_id":"%s","cluster":null,
                     "complete":false,"status":"unavailable","atomic_ui_state":false,
                     "multimedia":[{"screen":"primary","complete":false,"status":"unavailable",
                      "windows":[],"nodes":[],"error_code":"TREE_REJECTED","error":{"code":"TREE_REJECTED",
                      "outcome":"not_started","retryable":false,"message":"reason=application_window_unverified"}},null]}
                    """.formatted(StockOemWindows.PROFILE, SESSION));
                case "session.stop" -> RunFiles.parse("""
                    {"session_id":"%s","accepted":true,"cleanup":{"verified":true,
                     "supervisor_endpoint_closed":true,"supervisor_lock_released":true}}
                    """.formatted(SESSION));
                default -> throw new AssertionError(operation);
            };
            return new VoyemuClient.ProcessResult(0, false, OwnedSessionTest.envelope(request, result).toString(), "");
        });
        try (var owned = OwnedSession.start(client, StockOemWindows.PROFILE, machine, evidence, false)) {
            var identity = new StockOemWindows.Identity(SESSION, machine.toString(), "emulator-5574", PID, BOOT);
            var failure = assertThrows(IOException.class, () -> StockOemWindows.observe(owned, identity));
            assertTrue(failure.getMessage().contains("application_window_unverified"));
            assertEquals(List.of("info", "profile.get", "session.start", "session.status", "session.ui"),
                    requests);
        }
    }

    private static JsonObject snapshot(StockOemWindows.App app) throws IOException {
        boolean launcher = app == StockOemWindows.App.LAUNCHER;
        var tree = RunFiles.parse("""
            {"format":"voyemu.ui.v1","profile":"%s","session_id":"%s","status":"ready","complete":true,
             "boot_id":"%s","android_pid":%d,"source_instance":"observer-epoch","revision":"read-1","observation_id":"read-1",
             "screens":[{"screen":"primary","source":"android.ui","scope":"api28_default_display",
              "status":"ok","complete":true,"width":1920,"height":720,"display_id":0,"sdk_display_id":0,
              "boot_id":"%s","android_pid":%d,"coverage_basis":"accessibility_application_root","unavailable_windows":[],
              "windows":[{"id":3,"type":1,"layer":0,"package":"%s","title":"OEM",
               "active":%b,"input_focused":%b,"bounds":{"x":0,"y":0,"width":1920,"height":720}}],
              "nodes":[{"id":"root","window_id":3,"parent":null,"resource_id":"","package":"%s","visible":true},
               {"id":"control","window_id":%d,"resource_id":"%s","package":"%s","class":"android.widget.RadioButton",
                "visible":true,"enabled":true,"clickable":true,"actionable_candidate":true,
                "bounds":{"x":200,"y":80,"width":120,"height":90},
                "clipped_bounds":{"x":200,"y":80,"width":120,"height":90}}]}]}
            """.formatted(StockOemWindows.PROFILE, SESSION, BOOT, PID, BOOT, PID, app.owner(), !launcher, !launcher,
                app.owner(), launcher ? 4 : 3, app.resource(), app.owner()));
        if (launcher) primary(tree).getAsJsonArray("windows").add(RunFiles.parse("""
            {"id":4,"type":-1,"layer":1,"package":"com.qinggan.app.launcher","title":"",
             "active":false,"input_focused":false,"bounds":{"x":0,"y":0,"width":350,"height":720}}
            """));
        return tree;
    }

    private static JsonObject primary(JsonObject tree) {
        return tree.getAsJsonArray("screens").get(0).getAsJsonObject();
    }
}
