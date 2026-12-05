package ru.voboost.voyemu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** One same-boot diagnostic of the stock Free 6.0.3 primary screen. */
final class StockOemWindows {
    static final String PROFILE = "free-09-chinese-20260106-6.0.3";
    private static final String PRIMARY = "primary";
    private static final int MAX_SYSTEM_READS = 4;
    private static final int MAX_WINDOW_READS = 3;

    enum App {
        LAUNCHER("com.qinggan.app.launcher", "screen_up_all_app_icon"),
        SETTINGS("com.qinggan.app.setting", "menu_radio_network"),
        VEHICLE_SETTINGS("com.qinggan.app.vehiclesetting", "rb_menu_drive_preference");

        private final String owner;
        private final String resource;

        App(String owner, String resource) {
            this.owner = owner;
            this.resource = owner + ":id/" + resource;
        }

        String owner() { return owner; }
        String resource() { return resource; }
    }

    record Identity(String session, String machine, String serial, int pid, String boot) {}

    private record Endpoint(String serial, int pid) {}

    private StockOemWindows() {}

    static Identity identity(OwnedSession owned, Path machine) throws IOException, InterruptedException {
        var session = owned.session();
        var initial = endpoint(session, machine, owned.liveStatus());
        for (int read = 1; read <= MAX_SYSTEM_READS; read++) {
            JsonObject system = owned.stockWindowBoot();
            if (!initial.equals(endpoint(session, machine, owned.liveStatus()))) {
                throw new IOException("stock window diagnostic crossed the owned Android boot or endpoint");
            }
            if (!systemStarting(system)) return identity(session, machine, initial, system);
            if (read < MAX_SYSTEM_READS) Thread.sleep(250);
        }
        throw new IOException("Android system observation remained unavailable");
    }

    static Identity identity(VoyemuClient.Session session, Path machine, JsonObject status, JsonObject system)
            throws IOException {
        return identity(session, machine, endpoint(session, machine, status), system);
    }

    private static Endpoint endpoint(VoyemuClient.Session session, Path machine, JsonObject status) throws IOException {
        JsonObject android = object(object(status, "deliveries"), "android");
        int pid = integer(status, "android_pid");
        String serial = text(android, "serial");
        if (session.ownershipId() == null || !yes(status, "ok") || !flag(status, "stopped", false)
                || !session.id().equals(text(status, "session_id"))
                || !machine.toString().equals(text(status, "machine_seed")) || pid < 1
                || integer(android, "pid") != pid || !serial.matches("emulator-[0-9]{4,5}")) {
            throw new IOException("stock window diagnostic crossed the owned Android boot or endpoint");
        }
        return new Endpoint(serial, pid);
    }

    private static Identity identity(VoyemuClient.Session session, Path machine, Endpoint endpoint, JsonObject system)
            throws IOException {
        JsonObject value = object(system, "value");
        String boot = text(system, "boot_id");
        if (!Set.of("ready", "partial").contains(text(system, "status"))
                || !boot.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
                || !boot.equals(text(value, "boot_id")) || integer(value, "owned_android_pid") != endpoint.pid()) {
            throw new IOException("stock window diagnostic crossed the owned Android boot or endpoint");
        }
        return new Identity(session.id(), machine.toString(), endpoint.serial(), endpoint.pid(), boot);
    }

    private static boolean systemStarting(JsonObject system) {
        var empty = new JsonPrimitive("");
        return "unavailable".equals(text(system, "status"))
                && empty.equals(system.get("boot_id")) && empty.equals(system.get("source_instance"))
                && empty.equals(system.get("revision"))
                && JsonNull.INSTANCE.equals(system.get("value"))
                && system.get("coverage") instanceof JsonObject coverage
                && flag(coverage, "continuous", false) && yes(coverage, "gap");
    }

    static JsonObject observe(OwnedSession owned, Identity initial) throws IOException, InterruptedException {
        Set<String> observations = new HashSet<>();
        JsonArray windows = new JsonArray();
        App previous = null;
        for (App requested : App.values()) {
            if (requested != App.LAUNCHER) {
                requireLaunch(owned.launch(requested.owner(), initial.boot(), PRIMARY), initial, requested);
            }
            JsonObject frame = null;
            App shown = null;
            for (int read = 0; read < MAX_WINDOW_READS; ++read) {
                frame = owned.stockWindowUi();
                shown = foreground(frame, initial);
                if (!observations.add(text(frame, "observation_id")))
                    throw new IOException("stock UI reused an earlier observation");
                if (shown == requested) break;
                if (previous != null && shown != previous)
                    throw new IOException("unexpected OEM window during launch of " + requested.owner());
                if (read + 1 < MAX_WINDOW_READS) Thread.sleep(250);
            }
            if (shown != requested) throw new IOException("stock OEM window did not appear: " + requested.owner());
            JsonObject result = new JsonObject();
            result.addProperty("package", requested.owner());
            result.addProperty("observationId", text(frame, "observation_id"));
            result.add("inputCandidate", requireTarget(frame, owned.session(), requested));
            windows.add(result);
            previous = requested;
        }
        JsonObject proof = new JsonObject();
        proof.addProperty("schemaVersion", 1);
        proof.addProperty("profile", PROFILE);
        proof.addProperty("sessionId", initial.session());
        proof.addProperty("machine", initial.machine());
        proof.addProperty("serial", initial.serial());
        proof.addProperty("androidPid", initial.pid());
        proof.addProperty("bootId", initial.boot());
        proof.add("windows", windows);
        return proof;
    }

    static void requireLaunch(JsonObject launch, Identity expected, App app) throws IOException {
        if (!yes(launch, "accepted") || !yes(launch, "ok") || !PRIMARY.equals(text(launch, "screen"))
                || integer(launch, "display_id") != 0 || !expected.session().equals(text(launch, "session_id"))
                || !expected.machine().equals(text(launch, "machine_seed"))
                || !expected.boot().equals(text(launch, "boot_id")) || integer(launch, "android_pid") != expected.pid()
                || !app.owner().equals(text(launch, "package"))
                || !text(launch, "component").startsWith(app.owner() + "/")) {
            throw new IOException("stock OEM application launch receipt differs: " + app.owner());
        }
    }

    static App foreground(JsonObject observation, Identity expected) throws IOException {
        if (!"voyemu.ui.v1".equals(text(observation, "format")) || !PROFILE.equals(text(observation, "profile"))
                || !expected.session().equals(text(observation, "session_id"))
                || !expected.boot().equals(text(observation, "boot_id"))
                || integer(observation, "android_pid") != expected.pid()
                || !"ready".equals(text(observation, "status")) || !yes(observation, "complete")
                || text(observation, "observation_id").isBlank() || text(observation, "source_instance").isBlank()
                || text(observation, "revision").isBlank()) {
            throw new IOException("stock UI observation is incomplete or outside the owned Android boot");
        }
        JsonObject screen = primary(observation);
        if (!"ok".equals(text(screen, "status")) || !yes(screen, "complete")
                || !"android.ui".equals(text(screen, "source"))
                || !"api28_default_display".equals(text(screen, "scope"))
                || !"accessibility_application_root".equals(text(screen, "coverage_basis"))
                || integer(screen, "display_id") != 0 || integer(screen, "sdk_display_id") != 0
                || integer(screen, "width") != 1920 || integer(screen, "height") != 720
                || !expected.boot().equals(text(screen, "boot_id")) || integer(screen, "android_pid") != expected.pid()
                || !array(screen, "unavailable_windows").isEmpty()) {
            throw new IOException("stock UI primary display and application coverage are incomplete");
        }
        JsonObject window = applicationWindow(screen);
        App shown = null;
        for (App app : App.values()) if (app.owner().equals(text(window, "package"))) shown = app;
        if (shown == null) throw new IOException("unexpected foreground application in stock UI");
        if (shown != App.LAUNCHER && (!yes(window, "active") || !yes(window, "input_focused")))
            throw new IOException("stock OEM settings window has no input focus: " + shown.owner());
        for (JsonElement item : array(screen, "windows")) {
            JsonObject other = item.getAsJsonObject();
            boolean inactive = flag(other, "active", false) && flag(other, "input_focused", false);
            if (!inactive && !shown.owner().equals(text(other, "package")))
                throw new IOException("foreground OEM window is covered by another active or focused owner");
        }
        return shown;
    }

    static JsonObject requireTarget(JsonObject observation, VoyemuClient.Session session, App app) throws IOException {
        JsonObject screen = primary(observation);
        JsonObject application = applicationWindow(screen);
        if (!app.owner().equals(text(application, "package")))
            throw new IOException("requested OEM application is not the visible application window");
        UiTarget target = UiTarget.select(observation, PROFILE, session, PRIMARY, node ->
                app.owner().equals(text(node, "package")) && app.resource().equals(text(node, "resource_id")));
        JsonObject proof = target.expected();
        JsonObject owner = object(proof, "window");
        if (app != App.LAUNCHER && !application.get("id").equals(owner.get("id")))
            throw new IOException("OEM action is outside its application window");
        if (!contains(object(owner, "bounds"), target.x(), target.y()))
            throw new IOException("OEM action is outside its window bounds");
        for (JsonElement item : array(screen, "windows")) {
            JsonObject other = item.getAsJsonObject();
            if (!owner.get("id").equals(other.get("id")) && contains(object(other, "bounds"), target.x(), target.y())
                    && integer(other, "layer") >= integer(owner, "layer")) {
                throw new IOException("OEM action has a known overlapping window");
            }
        }
        return proof;
    }

    private static JsonObject applicationWindow(JsonObject screen) throws IOException {
        JsonObject result = null;
        Set<Integer> ids = new HashSet<>();
        for (JsonElement item : array(screen, "windows")) {
            if (!item.isJsonObject()) throw new IOException("invalid stock UI window");
            JsonObject window = item.getAsJsonObject();
            if (!ids.add(integer(window, "id"))) throw new IOException("duplicate stock UI window ID");
            if (integer(window, "type") != 1) continue;
            if (result != null) throw new IOException("ambiguous stock UI application window");
            result = window;
        }
        if (result == null) throw new IOException("stock UI application window is unavailable");
        return result;
    }

    private static JsonObject primary(JsonObject observation) throws IOException {
        JsonArray screens = array(observation, "screens");
        if (screens.size() != 1 || !screens.get(0).isJsonObject()
                || !PRIMARY.equals(text(screens.get(0).getAsJsonObject(), "screen")))
            throw new IOException("stock UI requires one primary display observation");
        return screens.get(0).getAsJsonObject();
    }

    private static boolean contains(JsonObject bounds, int x, int y) throws IOException {
        int left = integer(bounds, "x"), top = integer(bounds, "y");
        int width = integer(bounds, "width"), height = integer(bounds, "height");
        if (width < 0 || height < 0) throw new IOException("stock UI window geometry differs");
        return x >= left && x < (long) left + width && y >= top && y < (long) top + height;
    }

    private static JsonObject object(JsonObject frame, String key) throws IOException {
        if (!(frame.get(key) instanceof JsonObject value)) throw new IOException("stock observation lacks " + key);
        return value;
    }

    private static JsonArray array(JsonObject frame, String key) throws IOException {
        if (!(frame.get(key) instanceof JsonArray value)) throw new IOException("stock observation lacks " + key);
        return value;
    }

    private static String text(JsonObject frame, String key) {
        return frame.get(key) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : "";
    }

    private static int integer(JsonObject frame, String key) throws IOException {
        if (!(frame.get(key) instanceof JsonPrimitive value) || !value.isNumber()
                || !value.getAsString().matches("-?[0-9]{1,9}"))
            throw new IOException("stock observation has no integer " + key);
        return value.getAsInt();
    }

    private static boolean flag(JsonObject frame, String key, boolean expected) {
        return new JsonPrimitive(expected).equals(frame.get(key));
    }

    private static boolean yes(JsonObject frame, String key) {
        return flag(frame, key, true);
    }
}
