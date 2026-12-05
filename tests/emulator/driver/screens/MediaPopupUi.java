package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Reads the Android controller and the separately owned OEM popup from one primary UI sample. */
public final class MediaPopupUi {
    public static final String FIXTURE = "ru.voboost.tests.mediafixture.alpha";
    private static final String ISLAND = "com.qinggan.app.islandapp";
    private static final String TITLE = "Voboost Media Alpha — artwork track";
    private static final String ARTIST = "Voboost Fixture";

    public enum Playback {
        PAUSED("Voboost Media Alpha — plain track", 2),
        STOPPED_PLAIN("Voboost Media Alpha — plain track", 1),
        PLAYING(TITLE, 3),
        STOPPED(TITLE, 1);

        private final String title;
        private final int state;

        Playback(String title, int state) {
            this.title = title;
            this.state = state;
        }

        private String caption() {
            return "Session " + FIXTURE + " | " + title + " | " + ARTIST + " | usage=1 | state=" + state;
        }
    }

    public enum Popup { SHOWN, ABSENT, INCOMPLETE }

    private MediaPopupUi() {}

    public static boolean session(JsonObject surface, Playback expected) throws IOException {
        JsonObject readable = complete(surface);
        var windows = windows(readable);
        int matched = 0;
        for (JsonElement entry : readable.getAsJsonArray("nodes")) {
            JsonObject node = entry.getAsJsonObject();
            JsonObject window = windows.get(text(node, "window_id"));
            if (FIXTURE.equals(text(node, "package")) && window != null && FIXTURE.equals(text(window, "package"))
                    && "1".equals(field(window, "type")) && yes(window, "input_focused")
                    && expected.caption().equals(text(node, "text")) && fullyVisible(node)) {
                matched++;
            }
        }
        if (matched > 1) throw new IOException("Ambiguous fixture MediaController readback");
        return matched == 1;
    }

    public static Popup popup(JsonObject surface) throws IOException {
        JsonObject readable = complete(surface);
        var windows = windows(readable);
        JsonObject title = null;
        JsonObject artist = null;
        for (JsonElement entry : readable.getAsJsonArray("nodes")) {
            JsonObject node = entry.getAsJsonObject();
            String label = text(node, "text");
            if (!ISLAND.equals(text(node, "package")) || !yes(node, "visible")
                    || !(TITLE.equals(label) || ARTIST.equals(label))) continue;
            JsonObject window = windows.get(text(node, "window_id"));
            if (window == null || !ISLAND.equals(text(window, "package")) || !fullyVisible(node)) {
                return Popup.INCOMPLETE;
            }
            if (TITLE.equals(label)) {
                if (title != null) return Popup.INCOMPLETE;
                title = node;
            } else {
                if (artist != null) return Popup.INCOMPLETE;
                artist = node;
            }
        }
        if (title == null && artist == null) return Popup.ABSENT;
        return title != null && artist != null && text(title, "window_id").equals(text(artist, "window_id"))
                ? Popup.SHOWN : Popup.INCOMPLETE;
    }

    private static JsonObject complete(JsonObject surface) throws IOException {
        if (!"primary".equals(text(surface, "screen")) || !yes(surface, "complete")
                || !"ok".equals(text(surface, "status"))
                || surface.getAsJsonArray("windows") == null || surface.getAsJsonArray("nodes") == null
                || surface.getAsJsonArray("unavailable_windows") != null
                    && !surface.getAsJsonArray("unavailable_windows").isEmpty()) {
            throw new UiEvidence.Unavailable("Complete primary hierarchy required for Island and controller observations");
        }
        return UiEvidence.readable(surface);
    }

    private static Map<String, JsonObject> windows(JsonObject surface) throws IOException {
        Map<String, JsonObject> windows = new HashMap<>();
        for (JsonElement entry : surface.getAsJsonArray("windows")) {
            JsonObject window = entry.getAsJsonObject();
            if (!yes(window, "read_complete")) throw new UiEvidence.Unavailable("A primary window was unreadable");
            String id = text(window, "id");
            if (id.isEmpty() || windows.put(id, window) != null)
                throw new IOException("Invalid primary window identity");
        }
        return windows;
    }

    private static boolean fullyVisible(JsonObject node) {
        JsonElement clipped = node.get("clipped_bounds");
        if (!yes(node, "visible") || !yes(node, "present") || yes(node, "text_redacted")
                || clipped == null || !clipped.isJsonObject() || !clipped.equals(node.get("bounds"))) {
            return false;
        }
        var bounds = clipped.getAsJsonObject();
        return positive(bounds, "width") && positive(bounds, "height");
    }

    private static boolean positive(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && value.getAsBigDecimal().signum() > 0;
    }

    private static String field(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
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
}
