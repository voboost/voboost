package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonObject;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class SystemLanguagePickerTest {
    private JsonObject surface() throws Exception {
        return RunFiles.parse("{\"windows\":[{\"id\":\"w\",\"package\":\"com.qinggan.app.setting\",\"type\":1}],\"nodes\":["
            + "{\"id\":\"g\",\"window_id\":\"w\",\"package\":\"com.qinggan.app.setting\",\"resource_id\":\"com.qinggan.app.setting:id/display_language_radio_group\",\"parent\":null,\"visible\":true},"
            + "{\"id\":\"en\",\"window_id\":\"w\",\"package\":\"com.qinggan.app.setting\",\"resource_id\":\"com.qinggan.app.setting:id/display_language_radio_english\",\"parent\":\"g\",\"visible\":true,\"checkable\":true,\"checked\":true},"
            + "{\"id\":\"zh\",\"window_id\":\"w\",\"package\":\"com.qinggan.app.setting\",\"resource_id\":\"com.qinggan.app.setting:id/display_language_radio_chinese\",\"parent\":\"g\",\"visible\":true,\"checkable\":true,\"checked\":false}]}");
    }
    @Test void observesRussianAsTheThirdVisibleA9ChoiceAfterEnglish() throws Exception {
        JsonObject off = ordered(false);
        SystemLanguagePicker.requireA9Options(off, false);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(off, true));

        JsonObject on = ordered(true);
        SystemLanguagePicker.requireA9Options(on, true);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(on, false));
    }

    @Test void rejectsRussianBeforeEnglishAndAClippedRussianOption() throws Exception {
        JsonObject reordered = ordered(true);
        place(reordered.getAsJsonArray("nodes").get(3).getAsJsonObject(), 120);
        place(reordered.getAsJsonArray("nodes").get(1).getAsJsonObject(), 240);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(reordered, true));

        JsonObject clipped = ordered(true);
        clipped.getAsJsonArray("nodes").get(3).getAsJsonObject()
                .getAsJsonObject("clipped_bounds").addProperty("width", 60);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(clipped, true));
    }

    @Test void incompleteOrUnfocusedObservationCannotProveTheOptionIsAbsent() throws Exception {
        JsonObject incomplete = ordered(false);
        incomplete.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("read_complete", false);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(incomplete, false));

        JsonObject background = ordered(false);
        background.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("input_focused", false);
        assertThrows(IOException.class, () -> SystemLanguagePicker.requireA9Options(background, false));
    }

    private JsonObject ordered(boolean includeRussian) throws Exception {
        JsonObject ui = surface();
        var window = ui.getAsJsonArray("windows").get(0).getAsJsonObject();
        for (String flag : java.util.List.of("read_complete", "active", "input_focused")) window.addProperty(flag, true);
        var nodes = ui.getAsJsonArray("nodes");
        nodes.get(0).getAsJsonObject().addProperty("present", true);
        place(nodes.get(1).getAsJsonObject(), 120);
        place(nodes.get(2).getAsJsonObject(), 0);
        if (includeRussian) {
            JsonObject russian = RunFiles.parse("""
                    {"id":"ru","window_id":"w","package":"com.qinggan.app.setting","parent":"g",
                     "text":"Русский","visible":true,"checkable":true,"checked":false}
                    """);
            place(russian, 240);
            nodes.add(russian);
        }
        return ui;
    }

    private static void place(JsonObject radio, int x) {
        JsonObject bounds = new JsonObject();
        bounds.addProperty("x", x);
        bounds.addProperty("y", 240);
        bounds.addProperty("width", 110);
        bounds.addProperty("height", 70);
        radio.add("bounds", bounds);
        radio.add("clipped_bounds", bounds.deepCopy());
        radio.addProperty("present", true);
        radio.addProperty("enabled", true);
    }

    @Test void actualGroupDefinesTheOriginalSelectionAndOppositeTarget() throws Exception {
        JsonObject ui = surface(); var picker = SystemLanguagePicker.read(ui);
        assertEquals("en", picker.language()); assertEquals("zh", picker.target("zh"));
        ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("checked", false);
        ui.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("checked", true);
        assertEquals("zh", SystemLanguagePicker.read(ui).language());
    }
    @Test void generatedRussianContributionIsASeparateObservedChildAndNeverAnEnglishAlias()throws Exception {
        JsonObject ui=surface();var nodes=ui.getAsJsonArray("nodes");nodes.get(1).getAsJsonObject().addProperty("checked",false);
        nodes.add(RunFiles.parse("{\"id\":\"generated-ru\",\"window_id\":\"w\",\"package\":\"com.qinggan.app.setting\",\"resource_id\":\"\",\"text\":\"Русский\",\"parent\":\"g\",\"visible\":true,\"enabled\":true,\"checkable\":true,\"checked\":true}"));
        var selected=SystemLanguagePicker.read(ui);assertEquals("ru",selected.language());assertEquals("generated-ru",selected.target("ru"));assertEquals("en",selected.target("en"));
        nodes.get(3).getAsJsonObject().addProperty("resource_id","com.qinggan.app.setting:id/display_language_radio_russian");assertThrows(IOException.class,()->SystemLanguagePicker.read(ui));
    }
    @Test void russianTextOnAnOemResourceCannotBecomeAGeneratedContribution()throws Exception {
        JsonObject ui=surface();ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("text","Русский");ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("enabled",true);
        assertThrows(IOException.class,()->SystemLanguagePicker.read(ui));
        var nativeRadio=ui.getAsJsonArray("nodes").get(2).getAsJsonObject();nativeRadio.addProperty("resource_id","com.qinggan.app.setting:id/display_language_radio_russian");nativeRadio.addProperty("visible",false);assertThrows(IOException.class,()->SystemLanguagePicker.read(ui));
    }
    @Test void missingSelectionIsAWaitableTransitionButConflictingSelectionsAreAnError() throws Exception {
        JsonObject ui = surface(); ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("checked", false);
        assertThrows(SystemLanguagePicker.Unavailable.class, () -> SystemLanguagePicker.read(ui));
        ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("checked", true);
        ui.getAsJsonArray("nodes").get(2).getAsJsonObject().addProperty("checked", true);
        IOException error = assertThrows(IOException.class, () -> SystemLanguagePicker.read(ui));
        assertFalse(error instanceof SystemLanguagePicker.Unavailable);
    }
    @Test void foreignWindowCannotSupplyTheLanguageGroupOrItsRadio() throws Exception {
        JsonObject ui = surface(); ui.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("package", "com.android.settings");
        assertThrows(IOException.class, () -> SystemLanguagePicker.read(ui));
        JsonObject moved = surface(); moved.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("window_id", "foreign");
        assertThrows(IOException.class, () -> SystemLanguagePicker.read(moved));
    }
    @Test void cyclicAncestryIsNotASelectedLanguageAndCannotBeRetriedAsAValidControl() throws Exception {
        JsonObject ui = surface(); ui.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("parent", "en");
        IOException error = assertThrows(IOException.class, () -> SystemLanguagePicker.read(ui));
        assertFalse(error instanceof SystemLanguagePicker.Unavailable);
    }
}
