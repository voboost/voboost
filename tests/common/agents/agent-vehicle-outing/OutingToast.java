package ru.voboost.voyemu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Set;

/** Sampled OEM DelayDialog content paired with independently ordered guest CAN getter reads. */
public final class OutingToast {
    private static final String OWNER = "com.qinggan.app.vehicle";
    private static final String RESOURCE = OWNER + ":id/";
    private static final int TOAST_WINDOW_TYPE = 2113;
    private static final int OUTING = 4;
    private static final int PERF = 3;

    private OutingToast() {}

    public record Toast(String message, String screen, String window) {}

    public static final class NotObserved extends IOException {
        private static final long serialVersionUID = 1L;

        private NotObserved() {
            super("OEM Outing DelayDialog was not observed in the sampled attached-window hierarchy");
        }
    }

    /** The intervals establish sampled order. The UI source does not establish first presentation. */
    public static Toast require(JsonObject observation, VehicleCan.PowerSnapshot below,
            VehicleCan.PowerSnapshot before, VehicleCan.PowerSnapshot after, int mode, String language)
            throws IOException {
        String expected = expectedLabel(mode, language);
        before.requireNext(below);
        after.requireNext(before);
        if (VehicleCan.driveMode(below) != OUTING || VehicleCan.driveMode(before) != mode
                || VehicleCan.driveMode(after) != mode) {
            throw new IOException("Actual Outing and target mode were not confirmed around the UI sample");
        }
        if (!"voyemu.ui.v1".equals(text(observation, "format"))
                || !"android.ui".equals(text(observation, "source"))
                || !before.boot().equals(text(observation, "boot_id"))
                || !before.session().equals(text(observation, "session_id"))
                || text(observation, "source_instance").isBlank()
                || text(observation, "observation_id").isBlank()) {
            throw new IOException("Outing toast belongs to another UI source, boot or session");
        }

        String canClock = "host.steady:" + before.session();
        Interval low = interval(below.receipt(), "domain", canClock);
        Interval prior = interval(before.receipt(), "domain", canClock);
        Interval ui = interval(observation, "clock_domain", before.session());
        Interval next = interval(after.receipt(), "domain", canClock);
        if (low.end() > prior.start() || prior.end() > ui.start() || ui.end() > next.start()) {
            throw new IOException("Outing CAN/UI observation intervals do not establish sampled order");
        }

        Toast found = read(observation);
        if (!expected.equals(found.message())) {
            throw new IOException("OEM Outing toast did not name the confirmed actual mode: expected "
                    + expected + ", observed " + found.message());
        }
        return found;
    }

    public static String expectedLabel(int mode, String language) throws IOException {
        if (mode == PERF) {
            if ("zh".equals(language)) return "高能";
            if ("en".equals(language)) return "Perf";
        }
        if (mode == OUTING) {
            if ("zh".equals(language)) return "郊游";
            if ("en".equals(language)) return "Outing";
        }
        throw new IOException("Exact Free A9 OEM toast label is unavailable for mode " + mode
                + " and language " + language);
    }

    private static Toast read(JsonObject observation) throws IOException {
        Toast found = null;
        for (JsonElement surfaceItem : array(observation, "screens")) {
            JsonObject surface = object(surfaceItem, "screen");
            String screen = text(surface, "screen");
            if (!Set.of("primary", "secondary").contains(screen)
                    || !Set.of("ok", "partial").contains(text(surface, "status"))
                    || !"all_attached".equals(text(surface, "scope"))
                    || !"api28_viewserver_dump_wm_text_v1".equals(text(surface, "source"))) {
                continue;
            }

            JsonArray nodes = array(surface, "nodes");
            for (JsonElement windowItem : array(surface, "windows")) {
                JsonObject window = object(windowItem, "window");
                JsonElement display = window.get("display_id");
                String id = text(window, "id");
                if (id.isBlank() || !OWNER.equals(text(window, "package"))
                        || !"viewserver_legacy_dump".equals(text(window, "source"))
                        || !number(window.get("type"), TOAST_WINDOW_TYPE)
                        || !number(display) || !display.equals(surface.get("display_id"))
                        || !bool(window, "read_complete", true)) {
                    continue;
                }

                JsonObject root = node(nodes, id, "rootView");
                JsonObject content = node(nodes, id, "infoContent");
                JsonObject anim = node(nodes, id, "anim");
                if (root == null || content == null || anim == null
                        || !present(root) || !present(content) || !bool(anim, "present", true)
                        || !text(root, "id").equals(text(content, "parent"))
                        || !text(root, "id").equals(text(anim, "parent"))
                        || !"android.widget.TextView".equals(text(content, "class"))
                        || !"android.widget.TextView".equals(text(anim, "class"))
                        || !bool(content, "text_redacted", false)
                        || !positiveBounds(content.get("clipped_bounds"))) {
                    continue;
                }

                String message = text(content, "text");
                if (message.isBlank()) continue;
                if (found != null) throw new IOException("Ambiguous OEM Outing toast in the UI sample");
                found = new Toast(message, screen, id);
            }
        }
        if (found == null) throw new NotObserved();
        return found;
    }

    private static JsonObject node(JsonArray nodes, String window, String resource) throws IOException {
        JsonObject found = null;
        for (JsonElement item : nodes) {
            JsonObject candidate = object(item, "node");
            if (!window.equals(text(candidate, "window_id"))
                    || !OWNER.equals(text(candidate, "package"))
                    || !(RESOURCE + resource).equals(text(candidate, "resource_id"))) continue;
            if (found != null) throw new IOException("Duplicate OEM Outing toast node " + resource);
            found = candidate;
        }
        return found;
    }

    private static boolean present(JsonObject node) {
        return !text(node, "id").isBlank() && bool(node, "present", true) && bool(node, "visible", true);
    }

    private static boolean positiveBounds(JsonElement value) {
        if (value == null || !value.isJsonObject()) return false;
        JsonObject rect = value.getAsJsonObject();
        for (String field : Set.of("x", "y", "width", "height")) {
            if (!number(rect.get(field))) return false;
        }
        return rect.get("width").getAsLong() > 0 && rect.get("height").getAsLong() > 0;
    }

    private record Interval(long start, long end) {}

    private static Interval interval(JsonObject source, String domainField, String clock) throws IOException {
        JsonObject value = object(source.get("host_interval"), "host interval");
        if (!"host.steady".equals(text(value, domainField)) || !clock.equals(text(value, "clock_id")))
            throw new IOException("Outing observation is outside its session's host clock");
        long start = nanos(value, "start_ns"), end = nanos(value, "end_ns");
        if (end < start) throw new IOException("Outing observation interval is inverted");
        return new Interval(start, end);
    }

    private static long nanos(JsonObject value, String field) throws IOException {
        String raw = text(value, field);
        try {
            if (raw.matches("0|[1-9][0-9]{0,18}")) return Long.parseLong(raw);
        } catch (NumberFormatException outOfRange) {
            throw new IOException("Outing host clock exceeds signed nanosecond bounds", outOfRange);
        }
        throw new IOException("Outing host clock is missing or noncanonical");
    }

    private static boolean number(JsonElement element, int expected) {
        return number(element) && element.getAsLong() == expected;
    }

    private static boolean number(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                && element.getAsString().matches("0|[1-9][0-9]{0,9}");
    }

    private static JsonObject object(JsonElement value, String name) throws IOException {
        if (value == null || !value.isJsonObject()) throw new IOException("Malformed Outing " + name);
        return value.getAsJsonObject();
    }

    private static JsonArray array(JsonObject source, String key) throws IOException {
        JsonElement element = source.get(key);
        if (element == null || !element.isJsonArray()) throw new IOException("Missing Outing " + key);
        return element.getAsJsonArray();
    }

    private static String text(JsonObject source, String key) {
        JsonElement element = source.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : "";
    }

    private static boolean bool(JsonObject source, String key, boolean expected) {
        JsonElement element = source.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean() == expected;
    }
}

