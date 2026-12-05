package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class LauncherRegressionTest {
    @Test
    void comparesNamesAndScreenOrderInsteadOfHierarchyOrder() throws Exception {
        var stock = LauncherRegression.scene(tree("stock", "Settings", "Vehicle"));
        var enabled = tree("enabled", "Settings", "Vehicle");
        var reversedNodes = new JsonArray();
        var originalNodes = nodes(enabled);
        for (int index = originalNodes.size() - 1; index >= 0; index--) reversedNodes.add(originalNodes.get(index));
        primary(enabled).add("nodes", reversedNodes);
        stock.requireSameLayout(LauncherRegression.scene(enabled));
        assertEquals(List.of("Settings", "Vehicle"), stock.labels());
        assertThrows(IOException.class, () -> stock.requireSameLayout(
                LauncherRegression.scene(tree("reordered", "Vehicle", "Settings"))));
    }

    @Test
    void rejectsShiftedHitAreaAndLabelOrIconGeometry() throws Exception {
        var stock = LauncherRegression.scene(tree("stock", "Settings", "Vehicle"));
        for (int index : List.of(1, 2, 3)) {
            var changed = tree("enabled", "Settings", "Vehicle");
            var node = nodes(changed).get(index).getAsJsonObject();
            var bounds = node.getAsJsonObject("bounds");
            bounds.addProperty("height", bounds.get("height").getAsInt() - (index == 1 ? 1 : 5));
            node.add("clipped_bounds", bounds.deepCopy());
            var enabled = LauncherRegression.scene(changed);
            assertThrows(IOException.class, () -> stock.requireSameLayout(enabled));
        }
    }

    @Test
    void rejectsMissingOrAmbiguousOrPartialViewportEvidence() throws Exception {
        var partial = tree("partial", "Settings", "Vehicle");
        primary(partial).addProperty("complete", false);
        assertThrows(IOException.class, () -> LauncherRegression.scene(partial));
        var nonClickable = tree("not-clickable", "Settings", "Vehicle");
        nodes(nonClickable).get(1).getAsJsonObject().addProperty("clickable", false);
        assertThrows(IOException.class, () -> LauncherRegression.scene(nonClickable));
        var duplicateLabel = tree("duplicate-label", "Settings", "Settings");
        assertThrows(IOException.class, () -> LauncherRegression.scene(duplicateLabel));
        var changedViewport = tree("changed-viewport", "Settings", "Vehicle");
        primary(changedViewport).addProperty("width", 1921);
        assertThrows(IOException.class, () -> LauncherRegression.scene(tree("stock", "Settings", "Vehicle"))
                .requireSameLayout(LauncherRegression.scene(changedViewport)));
    }

    @Test
    void requiresAStableDistinctDestinationFromFreshSameWindowObservations() throws Exception {
        var before = LauncherRegression.scene(tree("before", "Settings", "Vehicle"));
        var after = LauncherRegression.scene(tree("after", "Gallery", "Weather"));
        var confirmed = LauncherRegression.scene(tree("confirmed", "Gallery", "Weather"));
        var swipe = LauncherRegression.swipe(before, after, confirmed, 620_000_000L, 910_000_000L);
        assertEquals(List.of("Gallery", "Weather"), swipe.destination().labels());
        assertEquals(620_000_000L, swipe.dispatchToDestinationObservedNs());
        assertTrue(swipe.dispatchToDestinationConfirmedNs() > swipe.dispatchToDestinationObservedNs());
        assertThrows(IOException.class, () -> LauncherRegression.swipe(before, after, after, 620L, 910L));
        assertThrows(IOException.class, () -> LauncherRegression.swipe(before, before, confirmed, 620L, 910L));
        assertThrows(IOException.class, () -> LauncherRegression.swipe(before, after, confirmed, 910L, 620L));
        var differentWindow = tree("replacement", "Gallery", "Weather");
        var screen = primary(differentWindow);
        screen.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("id", "replacement");
        for (var node : nodes(differentWindow)) node.getAsJsonObject().addProperty("window_id", "replacement");
        assertThrows(IOException.class, () -> LauncherRegression.swipe(before, after,
                LauncherRegression.scene(differentWindow), 620L, 910L));
    }

    private static JsonObject tree(String observation, String first, String second) throws IOException {
        var tree = RunFiles.parse("""
                {"format":"voyemu.ui.v1","profile":"a9","session_id":"session","boot_id":"boot",
                 "android_pid":42,"source_instance":"source","screens":[{"screen":"primary","status":"ok",
                 "complete":true,"scope":"api28_default_display","display_id":0,"width":1920,
                 "height":720,"windows":[{"id":"window","package":"com.qinggan.app.launcher",
                 "type":1,"read_complete":true,"active":true,"bounds":{"x":0,"y":0,"width":1920,"height":720}}],
                 "nodes":[]}]}
                """);
        tree.addProperty("observation_id", observation);
        nodes(tree).add(node("grid", "root", "all_app_view", "", 145, 0, 1775, 720));
        addItem(tree, 0, first, 195);
        addItem(tree, 1, second, 474);
        return tree;
    }

    private static void addItem(JsonObject tree, int slot, String label, int x) {
        var nodes = nodes(tree);
        String root = "slot-" + slot;
        nodes.add(node(root, "grid", "all_app_item", "", x, 130, 279, 189));
        nodes.add(node("icon-" + slot, root, "item_icon", "", x + 64, 130, 150, 150));
        nodes.add(node("label-" + slot, root, "item_name", label, x, 285, 279, 33));
    }

    private static JsonObject node(String id, String parent, String resource, String text,
            int x, int y, int width, int height) {
        var node = new JsonObject();
        node.addProperty("id", id);
        node.addProperty("parent", parent);
        node.addProperty("window_id", "window");
        node.addProperty("package", "com.qinggan.app.launcher");
        node.addProperty("resource_id", "com.qinggan.app.launcher:id/" + resource);
        node.addProperty("class", switch (resource) {
            case "all_app_view" -> "androidx.recyclerview.widget.RecyclerView";
            case "item_icon" -> "android.widget.ImageView";
            case "item_name" -> "android.widget.TextView";
            default -> "android.widget.LinearLayout";
        });
        node.addProperty("text", text);
        node.addProperty("present", true);
        node.addProperty("visible", true);
        node.addProperty("enabled", true);
        node.addProperty("clickable", "all_app_item".equals(resource));
        var bounds = new JsonObject();
        bounds.addProperty("x", x);
        bounds.addProperty("y", y);
        bounds.addProperty("width", width);
        bounds.addProperty("height", height);
        node.add("bounds", bounds);
        node.add("clipped_bounds", bounds.deepCopy());
        return node;
    }

    private static JsonArray nodes(JsonObject tree) { return primary(tree).getAsJsonArray("nodes"); }
    private static JsonObject primary(JsonObject tree) { return tree.getAsJsonArray("screens").get(0).getAsJsonObject(); }
}
