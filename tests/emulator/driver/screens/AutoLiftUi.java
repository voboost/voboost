package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** The OEM automatic-lift row and its neighbors in A9 Free Drive Preferences. */
public final class AutoLiftUi {
    public static final String MENU = VehicleUi.OWNER + ":id/rb_menu_drive_preference";
    public static final String SCROLL = VehicleUi.OWNER + ":id/fragment_drive_preference_scroll";
    private static final String MODULE = "fragment_auto_screen_module";
    private static final String ROW = "fragment_auto_screen_switch";

    private AutoLiftUi() {}

    public record Control(String nodeId, boolean checked, boolean enabled) {}

    /** A missing control proves hiding only when the expected slot is actually in the viewport. */
    public record Frame(String scrollNodeId, boolean slotVisible, Control control) {}

    public static Frame inspect(JsonObject surface) throws IOException {
        if (!"ok".equals(text(surface, "status")) || !yes(surface, "complete"))
            throw unavailable("complete primary hierarchy required");
        try {
            JsonObject view = UiEvidence.readable(surface);
            Map<String, JsonObject> nodes = new HashMap<>();
            if (view.getAsJsonArray("nodes").size() > 12000) throw unavailable("too many nodes");
            for (JsonElement item : view.getAsJsonArray("nodes")) {
                JsonObject node = item.getAsJsonObject();
                String id = text(node, "id");
                if (id.isBlank() || nodes.put(id, node) != null) throw unavailable("invalid node identity");
            }

            JsonObject menu = find(nodes, MENU, null);
            JsonObject scroll = find(nodes, SCROLL, null);
            if (menu == null || scroll == null || !widget(menu, "RadioButton") || !visible(menu)
                    || !yes(menu, "checkable") || !yes(menu, "checked") || !widget(scroll, "ScrollView")
                    || !visible(scroll) || !yes(scroll, "scrollable"))
                throw unavailable("selected Drive Preferences and its scroll view required");
            String window = text(scroll, "window_id");
            requireWindow(view, window);
            if (!window.equals(text(menu, "window_id"))) throw unavailable("menu and scroll windows differ");

            String scrollId = text(scroll, "id");
            JsonObject module = find(nodes, resource(MODULE), null);
            JsonObject row = find(nodes, resource(ROW), null);
            if (module == null && row == null) {
                JsonObject power = find(nodes, resource("fragment_power_mode_module"), null);
                JsonObject entry = find(nodes, resource("fragment_convenient_get_on_module"), null);
                return new Frame(scrollId, hasVisibleSlot(nodes, scroll, window, power, entry), null);
            }
            if (module == null || row == null || !childOf(row, module, window)
                    || !inScrollContent(nodes, module, scroll, window)
                    || !widget(module, "LinearLayout") || !widget(row, "RelativeLayout"))
                throw unavailable("automatic-lift module ancestry differs");
            if (!visible(module) || !visible(row)) return new Frame(scrollId, false, null);

            JsonObject widget = find(nodes, resource("hint_Switch_view"), text(row, "id"));
            JsonObject checkbox = widget == null ? null : find(nodes, resource("hint_switch_button"), text(widget, "id"));
            if (checkbox == null || !childOf(widget, row, window) || !childOf(checkbox, widget, window)
                    || !widget(widget, "RelativeLayout") || !widget(checkbox, "CheckBox") || !yes(checkbox, "checkable")
                    || !booleanField(checkbox, "checked") || !booleanField(checkbox, "enabled"))
                throw unavailable("exact automatic-lift checkbox required");
            if (!visible(widget) || !visible(checkbox) || !checkbox.get("bounds").equals(checkbox.get("clipped_bounds")))
                return new Frame(scrollId, false, null);
            boolean enabled = yes(checkbox, "enabled");
            if (enabled && (!yes(checkbox, "clickable") || !yes(checkbox, "actionable_candidate")))
                throw unavailable("enabled automatic-lift checkbox lacks a live action");
            return new Frame(scrollId, true, new Control(text(checkbox, "id"), yes(checkbox, "checked"), enabled));
        } catch (IllegalStateException | NullPointerException | NumberFormatException malformed) {
            throw new IOException("Malformed OEM automatic-lift hierarchy", malformed);
        }
    }

    private static boolean hasVisibleSlot(Map<String, JsonObject> nodes, JsonObject scroll, String window,
            JsonObject power, JsonObject entry) throws IOException {
        if (power == null || entry == null || !visible(power) || !visible(entry)) return false;
        if (!widget(power, "LinearLayout") || !widget(entry, "LinearLayout")
                || !inScrollContent(nodes, power, scroll, window) || !inScrollContent(nodes, entry, scroll, window)
                || !text(power, "parent").equals(text(entry, "parent")))
            throw unavailable("automatic-lift neighbors do not share the expected content");
        JsonObject powerClip = power.getAsJsonObject("clipped_bounds");
        JsonObject entryClip = entry.getAsJsonObject("clipped_bounds");
        long upper = (long) powerClip.get("y").getAsInt() + powerClip.get("height").getAsInt();
        int lower = entryClip.get("y").getAsInt();
        return upper <= lower && powerClip.get("x").equals(entryClip.get("x"));
    }

    private static boolean inScrollContent(Map<String, JsonObject> nodes, JsonObject node, JsonObject scroll, String window) {
        JsonObject content = nodes.get(text(node, "parent"));
        return content != null && widget(content, "LinearLayout") && childOf(content, scroll, window)
                && childOf(node, content, window);
    }

    private static boolean childOf(JsonObject child, JsonObject parent, String window) {
        return VehicleUi.OWNER.equals(text(child, "package")) && window.equals(text(child, "window_id"))
                && text(parent, "id").equals(text(child, "parent"));
    }

    private static JsonObject find(Map<String, JsonObject> nodes, String resource, String parent) throws IOException {
        JsonObject result = null;
        for (JsonObject node : nodes.values()) {
            if (!resource.equals(text(node, "resource_id")) || (parent != null && !parent.equals(text(node, "parent")))) continue;
            if (result != null || !VehicleUi.OWNER.equals(text(node, "package"))) throw unavailable("ambiguous owner for " + resource);
            result = node;
        }
        return result;
    }

    private static void requireWindow(JsonObject view, String id) throws IOException {
        JsonObject result = null;
        for (JsonElement item : view.getAsJsonArray("windows")) {
            JsonObject window = item.getAsJsonObject();
            if (!id.equals(text(window, "id"))) continue;
            if (result != null) throw unavailable("duplicate window identity");
            result = window;
        }
        if (id.isBlank() || result == null || !VehicleUi.OWNER.equals(text(result, "package"))
                || !"1".equals(result.get("type").getAsString()) || !yes(result, "read_complete")
                || !yes(result, "active") || !yes(result, "input_focused"))
            throw unavailable("focused OEM application window required");
    }

    private static boolean visible(JsonObject node) {
        if (!yes(node, "present") || !yes(node, "visible") || !node.has("clipped_bounds")) return false;
        JsonObject clip = node.getAsJsonObject("clipped_bounds");
        return clip.get("width").getAsInt() > 0 && clip.get("height").getAsInt() > 0;
    }

    private static boolean widget(JsonObject node, String simpleName) {
        return ("android.widget." + simpleName).equals(text(node, "class"));
    }

    private static String resource(String name) { return VehicleUi.OWNER + ":id/" + name; }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    private static boolean booleanField(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
    }

    private static boolean yes(JsonObject object, String key) {
        return booleanField(object, key) && object.get(key).getAsBoolean();
    }

    private static UiEvidence.Unavailable unavailable(String reason) {
        return new UiEvidence.Unavailable("OEM automatic lift unavailable: " + reason);
    }
}

