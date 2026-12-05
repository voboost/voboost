package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Visible rows of the stock Launcher HOME card's source popup. */
public final class MediaAppsLauncherUi {
    private static final String OWNER = "com.qinggan.app.launcher";
    private static final String RESOURCE = OWNER + ":id/";
    private static final Set<String> PANES = Set.of(RESOURCE + "fl_tab", RESOURCE + "fl_rcy");
    private static final Set<String> BLUETOOTH = Set.of("Bluetooth", "蓝牙音乐");
    private static final Set<String> USB = Set.of("USB music", "USB音乐");
    private static final Set<String> ONLINE = Set.of("Funn Audio", "Kuwo music", "Yun Ting", "Ximalaya",
            "腾讯爱趣听", "酷我音乐", "云听", "喜马拉雅");

    private MediaAppsLauncherUi() {}

    public static String title(JsonObject surface) throws IOException {
        var card = new Card(surface);
        Pane pane = card.pane();
        if (pane.parent() != null && visible(pane.parent()))
            throw unavailable("Launcher media source popup is already open");
        JsonObject title = card.title();
        if (!visible(title) || !yes(title, "enabled") || !yes(title, "clickable")
                || !yes(title, "actionable_candidate")) throw unavailable("Launcher media title is not actionable");
        return text(title, "id");
    }

    public static List<String> sources(JsonObject surface) throws IOException {
        var card = new Card(surface);
        return rows(card, card.pane()).stream().map(Row::label).toList();
    }

    public static String source(JsonObject surface, String label) throws IOException {
        var card = new Card(surface);
        Pane pane = card.pane();
        var matches = rows(card, pane).stream().filter(row -> row.label().equals(label)).toList();
        if (matches.size() != 1) throw unavailable("Launcher popup source label is absent or ambiguous");
        JsonObject node = matches.get(0).node();
        while (node != null && descendsFrom(card.nodes(), node, pane.list())) {
            if (!fullyVisible(node) || !yes(node, "enabled")) throw unavailable("Launcher source row is clipped or disabled");
            if (yes(node, "clickable") && yes(node, "actionable_candidate")) return text(node, "id");
            node = card.nodes().get(text(node, "parent"));
        }
        throw unavailable("Launcher popup source row is not actionable");
    }

    public static boolean playbackScreen(JsonObject surface, String owner, String label) {
        if (!"ok".equals(text(surface, "status")) || !yes(surface, "complete")) return false;
        JsonObject readable = UiEvidence.readable(surface);
        String window = "";
        for (JsonElement item : readable.getAsJsonArray("windows")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!owner.equals(text(candidate, "package")) || integer(candidate, "type") != 1
                    || !yes(candidate, "read_complete") || !yes(candidate, "input_focused")) continue;
            if (!window.isEmpty()) return false;
            window = text(candidate, "id");
        }
        if (window.isEmpty()) return false;
        int matches = 0;
        for (JsonElement item : readable.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (owner.equals(text(node, "package")) && window.equals(text(node, "window_id"))
                    && (label + " — playback screen").equals(text(node, "text")) && fullyVisible(node)
                    && !yes(node, "text_redacted")) ++matches;
        }
        return matches == 1;
    }

    private static List<Row> rows(Card card, Pane pane) throws IOException {
        if (!pane.isOpen()) throw unavailable("Launcher media source popup is not visible");
        var rows = new ArrayList<Row>();
        for (JsonObject node : card.nodes().values()) {
            if (!(RESOURCE + "tv_name").equals(text(node, "resource_id"))
                    || !descendsFrom(card.nodes(), node, pane.list())) continue;
            String label = text(node, "text");
            if (!fullyVisible(node) || yes(node, "text_redacted") || label.isBlank())
                throw unavailable("Launcher media source row lacks complete visible text");
            rows.add(new Row(integer(node.getAsJsonObject("clipped_bounds"), "y"), label, node));
        }
        rows.sort(Comparator.comparingInt(Row::position));
        if (rows.isEmpty() || rows.stream().map(Row::position).distinct().count() != rows.size())
            throw unavailable("Launcher media source row order is unavailable");
        return rows;
    }

    public static List<String> filteredStock(List<String> baseline) throws IOException {
        List<String> local = baseline.stream().filter(label -> !ONLINE.contains(label)).toList();
        if (local.size() != 2 || !BLUETOOTH.contains(local.get(0)) || !USB.contains(local.get(1))
                || local.size() == baseline.size() || baseline.stream().distinct().count() != baseline.size())
            throw new IOException("Stock source popup must show Bluetooth, USB and at least one known online source");
        return local;
    }

    private record Row(int position, String label, JsonObject node) {}

    private record Pane(JsonObject parent, JsonObject list) {
        boolean isOpen() {
            return parent != null && list != null && fullyVisible(parent) && fullyVisible(list);
        }
    }

    private static final class Card {
        private final Map<String, JsonObject> nodes = new HashMap<>();
        private final JsonObject anchor;
        private final JsonObject title;

        Card(JsonObject surface) throws IOException {
            if (!"ok".equals(text(surface, "status")) || !yes(surface, "complete"))
                throw unavailable("Complete Launcher primary hierarchy required");
            JsonObject readable = UiEvidence.readable(surface);
            String window = "";
            for (JsonElement item : readable.getAsJsonArray("windows")) {
                JsonObject candidate = item.getAsJsonObject();
                if (!OWNER.equals(text(candidate, "package")) || integer(candidate, "type") != 1
                        || !yes(candidate, "read_complete") || !yes(candidate, "input_focused")) continue;
                if (!window.isEmpty()) throw new IOException("Ambiguous focused Launcher window");
                window = text(candidate, "id");
            }
            if (window.isEmpty()) throw unavailable("Focused Launcher application window required");
            for (JsonElement item : readable.getAsJsonArray("nodes")) {
                JsonObject node = item.getAsJsonObject();
                if (!OWNER.equals(text(node, "package")) || !window.equals(text(node, "window_id"))) continue;
                String id = text(node, "id");
                if (id.isBlank() || nodes.put(id, node) != null) throw new IOException("Invalid Launcher node identity");
            }
            JsonObject found = null;
            JsonObject root = null;
            for (JsonObject candidate : nodes.values()) {
                if (!(RESOURCE + "ll_title").equals(text(candidate, "resource_id")) || !visible(candidate)) continue;
                JsonObject card = cardAncestor(candidate);
                if (card == null) continue;
                if (found != null) throw new IOException("Ambiguous Launcher media card title");
                found = candidate;
                root = card;
            }
            if (found == null) throw unavailable("Launcher HOME media card title required");
            title = found;
            anchor = root;
        }

        private JsonObject cardAncestor(JsonObject node) {
            for (int step = 0; step < 16 && node != null; step++, node = nodes.get(text(node, "parent"))) {
                if ((RESOURCE + "layout_container").equals(text(node, "resource_id"))) return node;
            }
            return null;
        }

        private Pane pane() throws IOException {
            JsonObject parent = null;
            JsonObject list = null;
            for (JsonObject node : nodes.values()) {
                if (!PANES.contains(text(node, "resource_id")) || !descendsFrom(nodes, node, anchor)) continue;
                if (parent != null) throw new IOException("Ambiguous Launcher media source popup");
                parent = node;
            }
            if (parent != null) for (JsonObject node : nodes.values()) {
                if (!(RESOURCE + "media_tab").equals(text(node, "resource_id")) || !descendsFrom(nodes, node, parent)) continue;
                if (list != null) throw new IOException("Ambiguous Launcher media source list");
                list = node;
            }
            return new Pane(parent, list);
        }

        private Map<String, JsonObject> nodes() { return nodes; }
        private JsonObject title() { return title; }
    }

    private static boolean descendsFrom(Map<String, JsonObject> nodes, JsonObject child, JsonObject ancestor) {
        String id = text(ancestor, "id");
        String parent = text(child, "parent");
        for (int step = 0; step < 16 && !parent.isEmpty(); step++) {
            if (id.equals(parent)) return true;
            JsonObject node = nodes.get(parent);
            if (node == null) break;
            parent = text(node, "parent");
        }
        return false;
    }

    private static boolean visible(JsonObject node) {
        JsonElement clip = node.get("clipped_bounds");
        if (clip == null || !clip.isJsonObject()) return false;
        JsonObject bounds = clip.getAsJsonObject();
        return yes(node, "present") && yes(node, "visible") && integer(bounds, "width") > 0
                && integer(bounds, "height") > 0;
    }

    private static boolean fullyVisible(JsonObject node) {
        return visible(node) && node.get("clipped_bounds").equals(node.get("bounds"));
    }

    private static UiEvidence.Unavailable unavailable(String message) { return new UiEvidence.Unavailable(message); }

    private static String text(JsonObject node, String field) {
        JsonElement value = node.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    private static boolean yes(JsonObject node, String field) {
        JsonElement value = node.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }

    private static int integer(JsonObject node, String field) {
        JsonElement value = node.get(field);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
        try { return value.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException malformed) { return -1; }
    }
}
