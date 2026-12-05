package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

final class MediaPopupUiTest {
    private static final String ISLAND = "com.qinggan.app.islandapp";
    private static final String FIXTURE = "ru.voboost.tests.mediafixture.alpha";
    private static final String TITLE = "Voboost Media Alpha — artwork track";
    private static final String ARTIST = "Voboost Fixture";

    @Test void readsPlayingMetadataFromTheFocusedFixtureController() throws Exception {
        JsonObject ui = frame();
        assertTrue(MediaPopupUi.session(ui, MediaPopupUi.Playback.PLAYING));
        assertFalse(MediaPopupUi.session(ui, MediaPopupUi.Playback.STOPPED));
        ui.getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("text",
                "Session ru.voboost.tests.mediafixture.alpha | Voboost Media Alpha — artwork track | "
                        + "Voboost Fixture | usage=2 | state=3");
        assertFalse(MediaPopupUi.session(ui, MediaPopupUi.Playback.PLAYING));
    }

    @Test void requiresBothVisibleTrackFieldsInTheSameIslandOwnedWindow() throws Exception {
        JsonObject ui = frame();
        addWindow(ui, 22, ISLAND, false);
        addNode(ui, 22, ISLAND, TITLE, true);
        addNode(ui, 11, FIXTURE, ARTIST, true);
        assertEquals(MediaPopupUi.Popup.INCOMPLETE, MediaPopupUi.popup(ui));

        addWindow(ui, 33, ISLAND, false);
        addNode(ui, 33, ISLAND, ARTIST, true);
        assertEquals(MediaPopupUi.Popup.INCOMPLETE, MediaPopupUi.popup(ui));

        ui.getAsJsonArray("nodes").remove(3);
        addNode(ui, 22, ISLAND, ARTIST, false);
        assertEquals(MediaPopupUi.Popup.INCOMPLETE, MediaPopupUi.popup(ui));
        ui.getAsJsonArray("nodes").get(3).getAsJsonObject().addProperty("visible", true);
        assertEquals(MediaPopupUi.Popup.SHOWN, MediaPopupUi.popup(ui));

        addNode(ui, 33, ISLAND, ARTIST, true);
        assertEquals(MediaPopupUi.Popup.INCOMPLETE, MediaPopupUi.popup(ui));
    }

    @Test void fixtureTextCannotSubstituteForAPopupOrPreventItsDisappearance() throws Exception {
        JsonObject ui = frame();
        addNode(ui, 11, FIXTURE, TITLE, true);
        addNode(ui, 11, FIXTURE, ARTIST, true);
        assertEquals(MediaPopupUi.Popup.ABSENT, MediaPopupUi.popup(ui));
        addNode(ui, 11, ISLAND, TITLE, true);
        addNode(ui, 11, ISLAND, ARTIST, true);
        assertEquals(MediaPopupUi.Popup.INCOMPLETE, MediaPopupUi.popup(ui));
    }

    @Test void anUnreadWindowCannotProveThePopupAbsent() {
        JsonObject ui = frame();
        ui.getAsJsonArray("unavailable_windows").add(22);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaPopupUi.popup(ui));
        ui.getAsJsonArray("unavailable_windows").remove(0);
        ui.addProperty("complete", false);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaPopupUi.popup(ui));
    }

    private static JsonObject frame() {
        JsonObject surface = JsonParser.parseString("""
                {"complete":true,"status":"ok","screen":"primary","nodes":[],"windows":[],"unavailable_windows":[]}
                """).getAsJsonObject();
        addWindow(surface, 11, FIXTURE, true);
        addNode(surface, 11, FIXTURE,
                "Session ru.voboost.tests.mediafixture.alpha | Voboost Media Alpha — artwork track | "
                        + "Voboost Fixture | usage=1 | state=3", true);
        return surface;
    }

    private static void addWindow(JsonObject ui, int id, String owner, boolean focused) {
        JsonObject window = new JsonObject();
        window.addProperty("id", id);
        window.addProperty("package", owner);
        window.addProperty("type", focused ? 1 : 3);
        window.addProperty("input_focused", focused);
        ui.getAsJsonArray("windows").add(window);
    }

    private static void addNode(JsonObject ui, int window, String owner, String text, boolean visible) {
        JsonObject node = new JsonObject();
        node.addProperty("id", "node-" + ui.getAsJsonArray("nodes").size());
        node.addProperty("window_id", window);
        node.addProperty("package", owner);
        node.addProperty("text", text);
        node.addProperty("visible", visible);
        node.add("bounds", JsonParser.parseString("{\"x\":5,\"y\":10,\"width\":200,\"height\":40}"));
        node.add("clipped_bounds", node.get("bounds").deepCopy());
        ui.getAsJsonArray("nodes").add(node);
    }
}
