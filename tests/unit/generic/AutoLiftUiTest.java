package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class AutoLiftUiTest {
    // Resource names, classes, relationships and viewport from the A9 Free 6.0.3 captures of 2026-11-09.
    private static JsonObject scene(boolean shown) throws IOException {
        JsonObject surface = RunFiles.parse("""
                {"screen":"primary","status":"ok","complete":true,"windows":[
                  {"id":17,"package":"com.qinggan.app.vehiclesetting","type":1,
                   "active":true,"input_focused":true}],"nodes":[]}
                """);
        JsonArray nodes = surface.getAsJsonArray("nodes");
        JsonObject menu = node(nodes, "menu", "menu-root", "rb_menu_drive_preference",
                "RadioButton", 175, 610, 268, 100);
        menu.addProperty("checkable", true);
        menu.addProperty("checked", true);
        JsonObject scroll = node(nodes, "scroll", "root", "fragment_drive_preference_scroll",
                "ScrollView", 485, 0, 723, 720);
        scroll.addProperty("scrollable", true);
        node(nodes, "content", "scroll", "", "LinearLayout", 485, 0, 723, 720);
        node(nodes, "power", "content", "fragment_power_mode_module", "LinearLayout", 485, 0, 705, 211);
        checkbox(nodes, "other", "power", false, 123);
        if (shown) {
            node(nodes, "module", "content", "fragment_auto_screen_module", "LinearLayout", 485, 236, 705, 301);
            node(nodes, "row", "module", "fragment_auto_screen_switch", "RelativeLayout", 485, 346, 705, 191);
            node(nodes, "widget", "row", "hint_Switch_view", "RelativeLayout", 485, 346, 705, 191);
            checkbox(nodes, "lift", "widget", true, 370);
        }
        node(nodes, "entry", "content", "fragment_convenient_get_on_module", "LinearLayout",
                485, shown ? 562 : 236, 705, shown ? 158 : 301);
        return surface;
    }

    private static JsonObject node(JsonArray nodes, String id, String parent, String resource, String type,
            int x, int y, int width, int height) {
        JsonObject node = new JsonObject();
        node.addProperty("id", id);
        node.addProperty("window_id", 17);
        node.addProperty("parent", parent);
        node.addProperty("package", VehicleUi.OWNER);
        node.addProperty("resource_id", resource.isEmpty() ? "" : VehicleUi.OWNER + ":id/" + resource);
        node.addProperty("class", "android.widget." + type);
        node.addProperty("visible", true);
        node.addProperty("enabled", true);
        JsonObject bounds = new JsonObject();
        bounds.addProperty("x", x);
        bounds.addProperty("y", y);
        bounds.addProperty("width", width);
        bounds.addProperty("height", height);
        node.add("bounds", bounds);
        node.add("clipped_bounds", bounds.deepCopy());
        nodes.add(node);
        return node;
    }

    private static void checkbox(JsonArray nodes, String id, String parent, boolean checked, int y) {
        JsonObject node = node(nodes, id, parent, "hint_switch_button", "CheckBox", 515, y, 85, 48);
        node.addProperty("checkable", true);
        node.addProperty("checked", checked);
        node.addProperty("clickable", true);
        node.addProperty("actionable_candidate", true);
    }

    private static JsonObject node(JsonObject surface, String id) {
        for (var item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (id.equals(node.get("id").getAsString())) return node;
        }
        throw new AssertionError("No fixture node " + id);
    }

    @Test void readsTheAutoLiftCheckboxAndIgnoresCommonSwitchIdsInOtherOemRows() throws Exception {
        JsonObject surface = scene(true);
        assertEquals(new AutoLiftUi.Control("lift", true, true), AutoLiftUi.inspect(surface).control());
        node(surface, "lift").addProperty("checked", false);
        node(surface, "lift").addProperty("enabled", false);
        node(surface, "lift").addProperty("actionable_candidate", false);
        assertEquals(new AutoLiftUi.Control("lift", false, false), AutoLiftUi.inspect(surface).control());
    }

    @Test void hiddenOutcomeRequiresTheExpectedSlotBetweenBothVisibleOemSections() throws Exception {
        JsonObject surface = scene(false);
        AutoLiftUi.Frame hidden = AutoLiftUi.inspect(surface);
        assertEquals("scroll", hidden.scrollNodeId());
        assertTrue(hidden.slotVisible());
        assertNull(hidden.control());

        node(surface, "entry").addProperty("visible", false);
        AutoLiftUi.Frame outsideViewport = AutoLiftUi.inspect(surface);
        assertFalse(outsideViewport.slotVisible());
        assertNull(outsideViewport.control());
    }

    @Test void aClippedCheckboxDoesNotProveEitherPresenceOrAbsence() throws Exception {
        JsonObject surface = scene(true);
        node(surface, "lift").getAsJsonObject("clipped_bounds").addProperty("height", 24);
        AutoLiftUi.Frame result = AutoLiftUi.inspect(surface);
        assertFalse(result.slotVisible());
        assertNull(result.control());
    }

    @Test void incompleteWrongTabOrUnfocusedScenesCannotProveAbsence() throws Exception {
        JsonObject incomplete = scene(false);
        incomplete.addProperty("complete", false);
        assertThrows(IOException.class, () -> AutoLiftUi.inspect(incomplete));

        JsonObject wrongTab = scene(false);
        node(wrongTab, "menu").addProperty("checked", false);
        assertThrows(IOException.class, () -> AutoLiftUi.inspect(wrongTab));

        JsonObject unfocused = scene(false);
        unfocused.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("input_focused", false);
        assertThrows(IOException.class, () -> AutoLiftUi.inspect(unfocused));
    }

    @Test void foreignOrDuplicateCheckboxesInTheOwnedRowCannotSupplyAState() throws Exception {
        JsonObject foreign = scene(true);
        node(foreign, "lift").addProperty("window_id", 18);
        assertThrows(IOException.class, () -> AutoLiftUi.inspect(foreign));

        JsonObject duplicate = scene(true);
        checkbox(duplicate.getAsJsonArray("nodes"), "second", "widget", false, 370);
        assertThrows(IOException.class, () -> AutoLiftUi.inspect(duplicate));
    }
}

