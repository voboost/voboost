package ru.voboost.tests.agents;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import ru.voboost.voyemu.UiEvidence;

/** OEM observations shared by the stock and enabled Launcher test phases. */
public final class LauncherRegression {
    private static final String OWNER = LauncherPage.OWNER;
    private static final String RESOURCE = OWNER + ":id/";
    private static final Set<String> GRID_CLASSES = Set.of("androidx.recyclerview.widget.RecyclerView",
            "com.qinggan.launcher.base.allapp.AllAppBarView");

    private LauncherRegression() {}

    public record Bounds(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        int centerX2() { return 2 * x + width; }
        int centerY2() { return 2 * y + height; }
        boolean contains(Bounds other) {
            return x <= other.x && y <= other.y && right() >= other.right() && bottom() >= other.bottom();
        }
        boolean intersects(Bounds other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }

    public record Item(String label, Bounds hitArea, Bounds icon, Bounds labelBounds) {}

    public record Viewport(int width, int height, int display, Bounds windowBounds, Bounds gridBounds) {}

    public record Scene(String profile, String session, String boot, int androidPid, String source,
            String observation, String window, Viewport viewport, List<Item> items) {
        public Scene { items = List.copyOf(items); }
        public List<String> labels() { return items.stream().map(Item::label).toList(); }

        public void requireSameLayout(Scene other) throws IOException {
            requireComparable(other);
            require(viewport.equals(other.viewport), "OEM Launcher window or grid geometry changed");
            require(items.equals(other.items), "OEM Launcher labels, slot order, icon, label or hit-area geometry changed");
        }

        public void requireFresh(Scene previous) throws IOException {
            requireComparable(previous);
            require(source.equals(previous.source) && window.equals(previous.window),
                    "Launcher UI source or window lifetime changed");
            require(!observation.equals(previous.observation), "Launcher observation was reused");
        }

        private void requireComparable(Scene other) throws IOException {
            require(profile.equals(other.profile) && session.equals(other.session) && boot.equals(other.boot)
                    && androidPid == other.androidPid && source.equals(other.source),
                    "Launcher observations have different session, boot or observer scope");
            require(viewport.width == other.viewport.width && viewport.height == other.viewport.height
                    && viewport.display == other.viewport.display, "Launcher display viewport changed");
        }

        public boolean disjointLabels(Scene previous) { return Collections.disjoint(labels(), previous.labels()); }
    }

    public record Swipe(Scene destination, long dispatchToDestinationObservedNs,
            long dispatchToDestinationConfirmedNs) {}

    public static Swipe swipe(Scene origin, Scene observed, Scene confirmed, long observedNs, long confirmedNs)
            throws IOException {
        observed.requireFresh(origin);
        confirmed.requireFresh(observed);
        confirmed.requireFresh(origin);
        require(origin.viewport.equals(observed.viewport) && origin.disjointLabels(observed),
                "one Launcher swipe did not reach a different page in the same grid");
        observed.requireSameLayout(confirmed);
        require(observedNs > 0 && confirmedNs > observedNs, "invalid host observation intervals for Launcher swipe");
        return new Swipe(confirmed, observedNs, confirmedNs);
    }

    public static Scene scene(JsonObject tree) throws IOException {
        try {
            require("voyemu.ui.v1".equals(text(tree, "format")), "Launcher UI format unavailable");
            var surface = UiEvidence.surface(tree, "primary");
            require(Set.of("api28_default_display", "api30_default_display").contains(text(surface, "scope"))
                    && "ok".equals(text(surface, "status")) && flag(surface, "complete"),
                    "complete primary Launcher accessibility observation unavailable");
            int width = number(surface, "width"), height = number(surface, "height");
            require(width > 0 && height > 0 && number(surface, "display_id") == 0, "primary display geometry unavailable");

            var windows = objects(surface, "windows");
            var launcherWindows = windows.stream().filter(window -> OWNER.equals(text(window, "package"))
                    && "1".equals(identity(window, "type"))).toList();
            require(launcherWindows.size() == 1, "unique OEM Launcher application window unavailable");
            var window = launcherWindows.get(0);
            String windowId = requiredText(window, "id");
            require(flag(window, "read_complete") && ownsFocus(window),
                    "current OEM Launcher window focus is unavailable");
            require(windows.stream().noneMatch(other -> other != window
                    && ownsFocus(other)), "another window owns primary UI focus");
            var windowBounds = bounds(window, "bounds");
            require(new Bounds(0, 0, width, height).contains(windowBounds), "Launcher window is outside the display");

            var nodes = objects(surface, "nodes");
            var ownerNodes = nodes.stream().filter(node -> windowId.equals(identity(node, "window_id"))
                    && OWNER.equals(text(node, "package"))).toList();
            var ids = new HashSet<String>();
            for (var node : ownerNodes)
                require(ids.add(requiredText(node, "id")), "duplicate Launcher node identity");
            var grid = unique(ownerNodes, "all_app_view", null);
            require(GRID_CLASSES.contains(text(grid, "class")) && flag(grid, "present")
                    && flag(grid, "visible") && flag(grid, "enabled"), "actual OEM All Apps grid unavailable");
            var gridBounds = visibleBounds(grid);
            require(windowBounds.contains(gridBounds), "Launcher grid is outside the application window");
            var items = items(ownerNodes, requiredText(grid, "id"), gridBounds);
            int androidPid = number(tree, "android_pid");
            require(androidPid > 0, "current Launcher Android process unavailable");
            return new Scene(requiredText(tree, "profile"), requiredText(tree, "session_id"), requiredText(tree, "boot_id"),
                    androidPid, requiredText(tree, "source_instance"), requiredText(tree, "observation_id"),
                    windowId, new Viewport(width, height, 0, windowBounds, gridBounds), items);
        } catch (RuntimeException malformed) {
            throw new IOException("malformed OEM Launcher observation", malformed);
        }
    }

    private static boolean ownsFocus(JsonObject window) { return flag(window, "active") || flag(window, "input_focused"); }

    private static List<Item> items(List<JsonObject> nodes, String grid, Bounds gridBounds) throws IOException {
        List<Item> items = new ArrayList<>();
        Set<String> labels = new HashSet<>();
        for (var node : nodes) {
            if (!grid.equals(text(node, "parent")) || !(RESOURCE + "all_app_item").equals(text(node, "resource_id"))
                    || !flag(node, "present") || !flag(node, "visible")) continue;
            var area = bounds(node, "bounds");
            if (!area.intersects(gridBounds)) continue; // An attached next-page holder may be outside the viewport.
            require(gridBounds.contains(area) && area.equals(visibleBounds(node)), "partially visible Launcher item");
            require(flag(node, "enabled") && flag(node, "clickable"), "OEM Launcher item is not a clickable hit area");
            String id = requiredText(node, "id");
            var icon = visibleBounds(unique(nodes, "item_icon", id));
            var labelNode = unique(nodes, "item_name", id);
            var labelBounds = visibleBounds(labelNode);
            String label = requiredText(labelNode, "text");
            require(area.contains(icon) && area.contains(labelBounds), "Launcher icon or label is outside its hit area");
            require(labels.add(label) && items.stream().noneMatch(item -> area.intersects(item.hitArea())),
                    "ambiguous Launcher item labels or overlapping hit areas");
            items.add(new Item(label, area, icon, labelBounds));
        }
        require(!items.isEmpty(), "no complete OEM Launcher item is visible");
        items.sort(Comparator.comparingInt((Item item) -> item.hitArea().centerY2())
                .thenComparingInt(item -> item.hitArea().centerX2()));
        return items;
    }

    private static Bounds visibleBounds(JsonObject node) throws IOException {
        var raw = bounds(node, "bounds");
        require(flag(node, "present") && flag(node, "visible") && raw.equals(bounds(node, "clipped_bounds")),
                "Launcher node lacks full visible bounds");
        return raw;
    }

    private static Bounds bounds(JsonObject node, String field) throws IOException {
        var box = node.getAsJsonObject(field);
        require(box != null, "Launcher bounds unavailable");
        var bounds = new Bounds(coordinate(box, "x"), coordinate(box, "y"), number(box, "width"), number(box, "height"));
        require(bounds.width > 0 && bounds.height > 0, "empty Launcher bounds");
        return bounds;
    }

    private static JsonObject unique(List<JsonObject> nodes, String resource, String parent) throws IOException {
        var matches = nodes.stream().filter(node -> (RESOURCE + resource).equals(text(node, "resource_id"))
                && (parent == null || parent.equals(text(node, "parent")))).toList();
        require(matches.size() == 1, "unique OEM Launcher " + resource + " unavailable");
        return matches.get(0);
    }

    private static List<JsonObject> objects(JsonObject value, String field) {
        return value.getAsJsonArray(field).asList().stream().map(JsonElement::getAsJsonObject).toList();
    }

    private static String identity(JsonObject value, String field) {
        var entry = value.get(field);
        return entry != null && entry.isJsonPrimitive() ? entry.getAsString() : "";
    }

    private static String text(JsonObject value, String field) {
        var entry = value.get(field);
        return entry != null && entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString() ? entry.getAsString() : "";
    }

    private static String requiredText(JsonObject value, String field) throws IOException {
        String entry = text(value, field);
        require(!entry.isBlank() && entry.length() <= 256 && entry.codePoints().noneMatch(Character::isISOControl),
                "Launcher " + field + " unavailable");
        return entry;
    }

    private static int number(JsonObject value, String field) throws IOException {
        int entry = coordinate(value, field);
        require(entry >= 0, "negative Launcher " + field);
        return entry;
    }

    private static int coordinate(JsonObject value, String field) throws IOException {
        var entry = value.get(field);
        require(entry != null && entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isNumber()
                && entry.getAsString().matches("-?[0-9]{1,9}"), "non-integer Launcher " + field);
        return entry.getAsInt();
    }

    private static boolean flag(JsonObject value, String field) {
        var entry = value.get(field);
        return entry != null && entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isBoolean() && entry.getAsBoolean();
    }

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }
}
