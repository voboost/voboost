package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Current OEM VehicleAir seat-memory panel and the two actions that open it. */
public final class GuestSeatUi {
    public static final String OWNER = "com.qinggan.app.vehicle";
    public static final String SEAT_TAB = "front_seat_btn";
    public static final Set<String> MEMORY_ENTRIES = Set.of("tv_driver_seat_memory", "tv_driver_seat_memory_low");

    public enum Panel { LOGIN, DRIVING_ONLY, ALL_SLOTS }

    private GuestSeatUi() {}

    public static Panel panel(JsonObject surface) throws IOException {
        var nodes = visibleNodes(surface);
        var login = resource(nodes, "login_seat_mirror_rl");
        var memory = resource(nodes, "main_seat_mirror_rl");
        boolean loginVisible = login != null, memoryVisible = memory != null;
        if (loginVisible == memoryVisible) throw unavailable("one current panel required");
        var panel = loginVisible ? login : memory;
        requireWindow(surface, panel, false);
        if (loginVisible) {
            if (!descendant(nodes, resource(nodes, "seat_login_tip1"), login)
                    || resource(nodes, "location_view1") != null || resource(nodes, "location_view2") != null
                    || resource(nodes, "location_view3") != null)
                throw unavailable("stock login prompt topology differs");
            return Panel.LOGIN;
        }
        if (resource(nodes, "seat_login_tip1") != null
                || !descendant(nodes, resource(nodes, "location_view1"), memory))
            throw unavailable("Driving slot topology differs");
        var second = resource(nodes, "location_view2");
        var third = resource(nodes, "location_view3");
        if (second == null && third == null) return Panel.DRIVING_ONLY;
        if (descendant(nodes, second, memory) && descendant(nodes, third, memory)) return Panel.ALL_SLOTS;
        throw unavailable("visible memory slots differ from the OEM topology");
    }

    public static String closeAction(JsonObject surface, Panel panel) throws IOException {
        var nodes = visibleNodes(surface);
        boolean login = panel == Panel.LOGIN;
        var root = resource(nodes, login ? "login_seat_mirror_rl" : "main_seat_mirror_rl");
        var close = resource(nodes, login ? "iv_close" : "iv_close_main");
        if (root == null || !descendant(nodes, close, root))
            throw unavailable("close action does not belong to the observed panel");
        return action(surface, Set.of(login ? "iv_close" : "iv_close_main"), false);
    }

    public static String action(JsonObject surface, Set<String> ids, boolean activity) throws IOException {
        var nodes = visibleNodes(surface);
        JsonObject target = null;
        for (String id : ids) {
            JsonObject node = resource(nodes, id);
            if (node == null) continue;
            if (target != null) throw unavailable("action is ambiguous");
            target = node;
        }
        if (target == null || !yes(target, "enabled") || !yes(target, "clickable")
                || !yes(target, "actionable_candidate") || !target.get("clipped_bounds").equals(target.get("bounds")))
            throw unavailable("current actionable OEM node required");
        requireWindow(surface, target, activity);
        return text(target, "id");
    }

    private static Map<String, JsonObject> visibleNodes(JsonObject surface) throws IOException {
        if (!yes(surface, "complete") || !"ok".equals(text(surface, "status"))
                || surface.getAsJsonArray("nodes").size() > 12000)
            throw unavailable("complete primary UI required");
        Map<String, JsonObject> nodes = new HashMap<>();
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (!OWNER.equals(text(node, "package")) || !yes(node, "present") || !yes(node, "visible")
                    || !node.has("clipped_bounds")) continue;
            JsonObject bounds = node.getAsJsonObject("clipped_bounds");
            if (bounds.get("width").getAsInt() <= 0 || bounds.get("height").getAsInt() <= 0) continue;
            String id = text(node, "id");
            if (id.isBlank() || nodes.put(id, node) != null) throw unavailable("node identity is not unique");
        }
        return nodes;
    }

    private static JsonObject resource(Map<String, JsonObject> nodes, String id) throws IOException {
        JsonObject found = null;
        for (JsonObject node : nodes.values()) {
            if (!(OWNER + ":id/" + id).equals(text(node, "resource_id"))) continue;
            if (found != null) throw unavailable("duplicate visible resource " + id);
            found = node;
        }
        return found;
    }

    private static boolean descendant(Map<String, JsonObject> nodes, JsonObject node, JsonObject root) {
        String window = text(root, "window_id");
        for (int depth = 0; node != null && depth < 32 && window.equals(text(node, "window_id")); depth++) {
            String parent = text(node, "parent");
            if (parent.equals(text(root, "id"))) return true;
            node = nodes.get(parent);
        }
        return false;
    }

    private static void requireWindow(JsonObject surface, JsonObject node, boolean activity) throws IOException {
        JsonObject found = null;
        for (JsonElement item : surface.getAsJsonArray("windows")) {
            JsonObject window = item.getAsJsonObject();
            if (!text(node, "window_id").equals(text(window, "id"))) continue;
            if (found != null) throw unavailable("window identity is ambiguous");
            found = window;
        }
        if (found == null || !OWNER.equals(text(found, "package")) || !yes(found, "read_complete")
                || activity && (!"1".equals(found.get("type").getAsString())
                        || !yes(found, "active") || !yes(found, "input_focused")))
            throw unavailable("current fully read OEM window required");
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    private static boolean yes(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }

    private static UiEvidence.Unavailable unavailable(String reason) {
        return new UiEvidence.Unavailable("OEM seat memory: " + reason);
    }
}
