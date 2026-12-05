package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class VehicleMenuLocalizationTest {
    private static final String DRIVE_RUSSIAN = "Предпочтения вождения";

    @Test void readsStockEnglishAndRussianWithTheEnglishFallback() {
        assertDoesNotThrow(() -> LocalizationUi.requireVehicleMenu(menu("Quick app", "Drv pref"), "en"));
        assertDoesNotThrow(() -> LocalizationUi.requireVehicleMenu(menu("Quick app", "Drv Pref"), "en"));
        assertDoesNotThrow(() -> LocalizationUi.requireVehicleMenu(menu("Quick app", DRIVE_RUSSIAN), "ru"));
    }

    @Test void rejectsStaleEnglishAndMissingEnglishFallbackForRussian() {
        assertThrows(UiEvidence.Unavailable.class,
                () -> LocalizationUi.requireVehicleMenu(menu("Quick app", "Drv pref"), "ru"));
        assertThrows(UiEvidence.Unavailable.class,
                () -> LocalizationUi.requireVehicleMenu(menu("快捷应用", DRIVE_RUSSIAN), "ru"));
        assertThrows(UiEvidence.Unavailable.class,
                () -> LocalizationUi.requireVehicleMenu(menu("Quick app", DRIVE_RUSSIAN), "en"));
    }

    @Test void requiresBothCaptionsFromTheSameVisibleOemMenu() {
        JsonObject separate = menu("Quick app", DRIVE_RUSSIAN);
        JsonObject secondMenu = node(separate, 0).deepCopy();
        secondMenu.addProperty("id", "other-menu");
        separate.getAsJsonArray("nodes").add(secondMenu);
        node(separate, 2).addProperty("parent", "other-menu");
        assertThrows(IOException.class, () -> LocalizationUi.requireVehicleMenu(separate, "ru"));

        JsonObject hidden = menu("Quick app", DRIVE_RUSSIAN);
        node(hidden, 1).addProperty("visible", false);
        assertThrows(IOException.class, () -> LocalizationUi.requireVehicleMenu(hidden, "ru"));

        JsonObject partial = menu("Quick app", DRIVE_RUSSIAN);
        partial.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("read_complete", false);
        assertThrows(IOException.class, () -> LocalizationUi.requireVehicleMenu(partial, "ru"));
    }

    @Test void rejectsLabelsFromAnUnfocusedOrNonApplicationWindow() {
        JsonObject unfocused = menu("Quick app", DRIVE_RUSSIAN);
        unfocused.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("input_focused", false);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireVehicleMenu(unfocused, "ru"));

        JsonObject overlay = menu("Quick app", DRIVE_RUSSIAN);
        overlay.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("type", 2);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireVehicleMenu(overlay, "ru"));
    }

    private static JsonObject menu(String quick, String drive) {
        JsonObject surface = JsonParser.parseString("""
                {"status":"ok","complete":true,"windows":[
                  {"id":"8","type":1,"package":"com.qinggan.app.vehiclesetting",
                   "active":true,"input_focused":true,"read_complete":true}
                ],"nodes":[
                  {"id":"menu","window_id":"8","package":"com.qinggan.app.vehiclesetting",
                   "resource_id":"com.qinggan.app.vehiclesetting:id/rg_main_menu","visible":true,"present":true},
                  {"id":"quick","parent":"menu","window_id":"8","package":"com.qinggan.app.vehiclesetting",
                   "resource_id":"com.qinggan.app.vehiclesetting:id/rb_menu_quick_setting",
                   "class":"com.pateo.material.widgets.BoldRadioButton","visible":true,"present":true,"text_redacted":false,
                   "bounds":{"x":30,"y":50,"width":268,"height":100},"clipped_bounds":{"x":30,"y":50,"width":268,"height":100}},
                  {"id":"drive","parent":"menu","window_id":"8","package":"com.qinggan.app.vehiclesetting",
                   "resource_id":"com.qinggan.app.vehiclesetting:id/rb_menu_drive_preference",
                   "class":"android.widget.RadioButton","visible":true,"present":true,"text_redacted":false,
                   "bounds":{"x":30,"y":450,"width":268,"height":100},"clipped_bounds":{"x":30,"y":450,"width":268,"height":100}}
                ]}
                """).getAsJsonObject();
        node(surface, 1).addProperty("text", quick);
        node(surface, 2).addProperty("text", drive);
        return surface;
    }

    private static JsonObject node(JsonObject surface, int index) {
        return surface.getAsJsonArray("nodes").get(index).getAsJsonObject();
    }
}
