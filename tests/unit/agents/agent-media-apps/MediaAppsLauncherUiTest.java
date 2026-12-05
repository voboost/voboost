package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

final class MediaAppsLauncherUiTest {
    private static final String LAUNCHER = "com.qinggan.app.launcher";

    @Test void readsOnlyTheVisibleSourcePaneOnTheHomeCard() throws IOException {
        JsonObject surface = stock();
        assertEquals(List.of("Funn Audio", "Bluetooth", "USB music", "Yun Ting", "Ximalaya"),
                MediaAppsLauncherUi.sources(surface));
        assertThrows(UiEvidence.Unavailable.class, () -> MediaAppsLauncherUi.title(surface));
        surface.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("visible", false);
        assertEquals("title", MediaAppsLauncherUi.title(surface));
    }

    @Test void doesNotInferTheListFromAHiddenPaneOrPartialObservation() {
        JsonObject hidden = stock();
        hidden.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("visible", false);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaAppsLauncherUi.sources(hidden));

        JsonObject partial = stock();
        partial.addProperty("complete", false);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaAppsLauncherUi.sources(partial));
    }

    @Test void rejectsAnIncompleteClippedList() {
        JsonObject surface = stock();
        surface.getAsJsonArray("nodes").get(7).getAsJsonObject().getAsJsonObject("clipped_bounds")
                .addProperty("height", 14);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaAppsLauncherUi.sources(surface));
    }

    @Test void selectsOnlyTheClickableRowInsideThePopup() throws IOException {
        JsonObject surface = stock();
        JsonArray nodes = surface.getAsJsonArray("nodes");
        JsonObject item = node("item", "pane", "", "android.widget.FrameLayout", "", 160);
        item.addProperty("clickable", true);
        item.addProperty("actionable_candidate", true);
        nodes.get(4).getAsJsonObject().addProperty("parent", "item");
        nodes.get(10).getAsJsonObject().addProperty("text", "Bluetooth");
        nodes.add(item);
        assertEquals("item", MediaAppsLauncherUi.source(surface, "Bluetooth"));
        item.addProperty("visible", false);
        assertThrows(UiEvidence.Unavailable.class, () -> MediaAppsLauncherUi.source(surface, "Bluetooth"));
    }

    @Test void playbackTextMustBelongToTheFocusedFixtureWindow() {
        String owner = "ru.voboost.tests.mediafixture.bravo";
        JsonObject surface = stock();
        JsonObject window = surface.getAsJsonArray("windows").get(0).getAsJsonObject();
        window.addProperty("package", owner);
        JsonObject title = node("playback", "", "", "android.widget.TextView", "Voboost Media Bravo — playback screen", 40);
        surface.getAsJsonArray("nodes").add(title);
        assertFalse(MediaAppsLauncherUi.playbackScreen(surface, owner, "Voboost Media Bravo"));
        title.addProperty("package", owner);
        assertTrue(MediaAppsLauncherUi.playbackScreen(surface, owner, "Voboost Media Bravo"));
        window.addProperty("input_focused", false);
        assertFalse(MediaAppsLauncherUi.playbackScreen(surface, owner, "Voboost Media Bravo"));
    }

    @Test void exactStockRowsDetermineTheFilteredListInBothOemLocales() throws IOException {
        assertEquals(List.of("Bluetooth", "USB music"), MediaAppsLauncherUi.filteredStock(
                List.of("Funn Audio", "Bluetooth", "USB music", "Yun Ting", "Ximalaya")));
        assertEquals(List.of("蓝牙音乐", "USB音乐"), MediaAppsLauncherUi.filteredStock(
                List.of("酷我音乐", "蓝牙音乐", "USB音乐", "云听", "喜马拉雅")));
        assertThrows(IOException.class, () -> MediaAppsLauncherUi.filteredStock(List.of("Bluetooth", "USB music")));
        assertThrows(IOException.class, () -> MediaAppsLauncherUi.filteredStock(List.of("Bluetooth", "USB music", "Other")));
    }

    private static JsonObject stock() {
        JsonObject surface = new JsonObject();
        surface.addProperty("status", "ok");
        surface.addProperty("complete", true);
        JsonObject window = new JsonObject();
        window.addProperty("id", "w");
        window.addProperty("type", 1);
        window.addProperty("package", LAUNCHER);
        window.addProperty("input_focused", true);
        window.addProperty("read_complete", true);
        JsonArray windows = new JsonArray();
        windows.add(window);
        surface.add("windows", windows);
        JsonArray nodes = new JsonArray();
        nodes.add(node("card", "", "layout_container", "android.widget.FrameLayout", "", 0));
        JsonObject title = node("title", "card", "ll_title", "android.widget.LinearLayout", "", 0);
        title.addProperty("clickable", true);
        title.addProperty("actionable_candidate", true);
        nodes.add(title);
        nodes.add(node("frame", "card", "fl_tab", "android.widget.FrameLayout", "", 80));
        nodes.add(node("pane", "frame", "media_tab", "com.pateo.voyah.mediaCard.home.view.mediaTab.MediaTabView97a", "", 80));
        nodes.add(node("one", "pane", "tv_name", "android.widget.TextView", "Bluetooth", 160));
        nodes.add(node("two", "pane", "tv_name", "android.widget.TextView", "USB music", 240));
        nodes.add(node("three", "pane", "tv_name", "android.widget.TextView", "Yun Ting", 320));
        nodes.add(node("four", "pane", "tv_name", "android.widget.TextView", "Ximalaya", 400));
        nodes.add(node("zero", "pane", "tv_name", "android.widget.TextView", "Funn Audio", 80));
        nodes.add(node("detached", "", "media_tab", "com.pateo.voyah.mediaCard.home.view.mediaTab.MediaTabView97a", "", 10));
        nodes.add(node("unrelated", "detached", "tv_name", "android.widget.TextView", "Not the active popup", 10));
        surface.add("nodes", nodes);
        return surface;
    }

    private static JsonObject node(String id, String parent, String resource, String className, String value, int y) {
        JsonObject node = new JsonObject();
        node.addProperty("id", id);
        node.addProperty("parent", parent);
        node.addProperty("resource_id", resource.isEmpty() ? "" : LAUNCHER + ":id/" + resource);
        node.addProperty("class", className);
        node.addProperty("text", value);
        node.addProperty("package", LAUNCHER);
        node.addProperty("window_id", "w");
        node.addProperty("present", true);
        node.addProperty("visible", true);
        node.addProperty("enabled", true);
        node.addProperty("text_redacted", false);
        JsonObject bounds = new JsonObject();
        bounds.addProperty("x", 0);
        bounds.addProperty("y", y);
        bounds.addProperty("width", 100);
        bounds.addProperty("height", 30);
        node.add("bounds", bounds);
        node.add("clipped_bounds", bounds.deepCopy());
        return node;
    }
}
