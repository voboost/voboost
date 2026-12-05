package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import org.junit.jupiter.api.Test;

class LauncherApplicationsUiTest {
    @Test void onlyTapsAnActionWhoseOemRowBelongsToTheOwnedFixture() throws Exception {
        JsonObject surface = new JsonObject();
        surface.addProperty("status", "ok");
        surface.addProperty("complete", true);
        JsonArray nodes = new JsonArray();
        surface.add("nodes", nodes);
        nodes.add(node("content", "", "", "", 10));
        nodes.add(node("fixture", "content", "", "", 40));
        nodes.add(node("fixture-inner", "fixture", "", "", 40));
        nodes.add(node("fixture-title", "fixture-inner", "Voboost Fixture", "hint_switch_title", 40));
        nodes.add(node("action-row", "content", "", "", 110));
        JsonObject button = node("stop", "action-row", "Stop", "", 110);
        button.addProperty("clickable", true);
        nodes.add(button);
        assertEquals("stop", LauncherApplicationsUi.fixtureAction(surface, List.of("Stop")));

        // Another application row is now between the fixed fixture and the identical button caption.
        nodes.add(node("foreign", "content", "", "", 80));
        nodes.add(node("foreign-inner", "foreign", "", "", 80));
        JsonObject title = node("foreign-title", "foreign-inner", "Another package", "hint_switch_title", 80);
        title.addProperty("visible", false);
        nodes.add(title);
        assertThrows(UiEvidence.Unavailable.class, () -> LauncherApplicationsUi.fixtureAction(surface, List.of("Stop")));
    }

    @Test void refusesAnActionFromAPartialApplicationsHierarchy() {
        JsonObject surface = new JsonObject();
        surface.addProperty("status", "partial");
        surface.addProperty("complete", false);
        assertThrows(UiEvidence.Unavailable.class, () -> LauncherApplicationsUi.fixtureAction(surface, List.of("Stop")));
    }

    private static JsonObject node(String id, String parent, String label, String resource, int top) {
        JsonObject node = new JsonObject();
        node.addProperty("id", id);
        node.addProperty("parent", parent);
        node.addProperty("window_id", "settings");
        node.addProperty("package", LauncherApplicationsUi.OWNER);
        node.addProperty("resource_id", resource.isBlank() ? "" : LauncherApplicationsUi.OWNER + ":id/" + resource);
        node.addProperty("text", label);
        node.addProperty("class", "android.widget.RelativeLayout");
        node.addProperty("enabled", true);
        node.addProperty("visible", true);
        JsonObject bounds = new JsonObject();
        bounds.addProperty("y", top);
        node.add("bounds", bounds);
        return node;
    }
}
