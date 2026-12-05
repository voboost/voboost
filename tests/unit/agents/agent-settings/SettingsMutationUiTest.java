package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class SettingsMutationUiTest {
    private static final String ARCHIVED_MESSAGE =
            "Change was not confirmed. Check the selected setting and try again.";
    private static final String CURRENT_TIMEOUT =
            "Startup mode: save setting — the service did not confirm saving within 10 seconds. "
                    + "The setting may have been saved; check its state.";

    @Test
    void readsOnlyAnExactMessageInTheObservedOemWindow() throws Exception {
        var surface = archivedToast();
        assertEquals("86", SettingsMutationUi.toast(surface, ARCHIVED_MESSAGE).orElseThrow());
        assertTrue(SettingsMutationUi.toast(surface, CURRENT_TIMEOUT).isEmpty());
        content(surface).addProperty("text", CURRENT_TIMEOUT);
        assertEquals("86", SettingsMutationUi.toast(surface, SettingsMutationUi.timeoutMessage("en")).orElseThrow());
    }

    @Test
    void rejectsToastTextInTheApplicationOrInAnUnverifiedWindow() throws Exception {
        for (String reason : new String[] {"application window", "different owner", "detached content",
                "hidden content", "redacted content", "no visible bounds", "wrong display", "partial sample"}) {
            var surface = archivedToast();
            var window = surface.getAsJsonArray("windows").get(0).getAsJsonObject();
            switch (reason) {
                case "application window" -> window.addProperty("type", 1);
                case "different owner" -> window.addProperty("package", "com.other.app");
                case "detached content" -> content(surface).addProperty("parent", "5");
                case "hidden content" -> content(surface).addProperty("visible", false);
                case "redacted content" -> content(surface).addProperty("text_redacted", true);
                case "no visible bounds" -> content(surface).getAsJsonObject("clipped_bounds").addProperty("height", 0);
                case "wrong display" -> surface.addProperty("display_id", 1);
                case "partial sample" -> {
                    surface.addProperty("complete", false);
                    surface.addProperty("status", "partial");
                }
                default -> throw new AssertionError(reason);
            }
            assertTrue(SettingsMutationUi.toast(surface, ARCHIVED_MESSAGE).isEmpty(), reason);
        }
    }

    @Test
    void disappearanceRequiresCompleteWindowCoverageAndAnAbsentWindow() throws Exception {
        var surface = archivedToast();
        content(surface).addProperty("visible", false);
        assertFalse(SettingsMutationUi.dismissed(surface, "86"));
        surface.getAsJsonArray("windows").remove(0);
        assertTrue(SettingsMutationUi.dismissed(surface, "86"));
        surface.addProperty("complete", false);
        surface.addProperty("status", "partial");
        assertFalse(SettingsMutationUi.dismissed(surface, "86"));
    }

    @Test
    void unchangedInitialSelectionDoesNotProveReturnFromPending() throws Exception {
        var initial = selection("interface", "en");
        var pending = selection("hidden", "en");
        assertEquals(SettingsMutationUi.Stage.WAITING_FOR_PENDING,
                SettingsMutationUi.stage(initial, "hidden", false, initial));
        assertEquals(SettingsMutationUi.Stage.PENDING,
                SettingsMutationUi.stage(initial, "hidden", false, pending));
        assertEquals(SettingsMutationUi.Stage.RESTORED,
                SettingsMutationUi.stage(initial, "hidden", true, initial));
        assertThrows(IOException.class,
                () -> SettingsMutationUi.stage(initial, "hidden", true, selection("none", "en")));
        assertThrows(IOException.class,
                () -> SettingsMutationUi.stage(initial, "hidden", true, selection("interface", "zh")));
    }

    private static StartupControls selection(String mode, String language) {
        return new StartupControls(mode, language, Map.of());
    }

    private static JsonObject content(JsonObject surface) {
        return surface.getAsJsonArray("nodes").get(2).getAsJsonObject();
    }

    private static JsonObject archivedToast() throws IOException {
        // Minimal excerpt of the observed primary surface in
        // plans/2026-10-24/runtime318-outing/outing-agent-enable-readback318-result.json.
        return RunFiles.parse("""
            {"scope":"api28_default_display","status":"ok","screen":"primary","complete":true,"display_id":0,
             "windows":[{"active":false,"input_focused":false,"id":86,
               "identity_basis":"accessibility_window_id_and_metadata","package":"com.qinggan.app.setting","type":-1}],
             "nodes":[
               {"id":"5","parent":null,"window_id":86,"package":"com.qinggan.app.setting",
                "class":"android.widget.FrameLayout","resource_id":"","visible":true,"text":"","text_redacted":false},
               {"id":"6","parent":"5","window_id":86,"package":"com.qinggan.app.setting",
                "class":"android.widget.RelativeLayout","resource_id":"com.qinggan.app.setting:id/rootView",
                "visible":true,"text":"","text_redacted":false},
               {"id":"7","parent":"6","window_id":86,"package":"com.qinggan.app.setting",
                "class":"android.widget.TextView","resource_id":"com.qinggan.app.setting:id/infoContent",
                "visible":true,"text":"Change was not confirmed. Check the selected setting and try again.",
                "text_redacted":false,"clipped_bounds":{"height":100,"width":1360,"x":280,"y":10}}]}
            """);
    }
}
