package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class LocalizationUiTest {
    private static JsonObject systemUi(String label) {
        var surface = parse("""
                {"status":"ok","complete":true,"windows":[{"id":"8","package":"com.qinggan.systemui","read_complete":true}],
                 "nodes":[{"id":"22","window_id":"8","package":"com.qinggan.systemui","resource_id":"com.qinggan.systemui:id/tv_pm_2_5_outcar",
                 "class":"android.widget.TextView","present":true,"visible":true,"text_redacted":false,
                 "bounds":{"x":5,"y":6,"width":70,"height":20},"clipped_bounds":{"x":5,"y":6,"width":70,"height":20}}]}
                """);
        selected(surface).addProperty("text", label);
        return surface;
    }

    @Test void recognizesOnlyTheOemOutdoorGradeZeroToFifty() throws Exception {
        assertEquals("车外优", LocalizationUi.outdoorAirQuality(systemUi("车外优")));
        assertEquals("车外Excellent", LocalizationUi.outdoorAirQuality(systemUi("车外Excellent")));
        assertEquals("车外Отличное", LocalizationUi.outdoorAirQuality(systemUi("车外Отличное")));
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(systemUi("车外良")));
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(systemUi("Excellent")));
    }

    @Test void rejectsTheSameCaptionWhenHiddenClippedRedactedOrForeign() {
        for (String field : new String[] {"window_id", "package", "class", "resource_id"}) {
            JsonObject surface = systemUi("车外Excellent");
            selected(surface).addProperty(field, "foreign");
            assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(surface), field);
        }
        for (String field : new String[] {"present", "visible", "text_redacted"}) {
            JsonObject surface = systemUi("车外Excellent");
            selected(surface).addProperty(field, field.equals("text_redacted"));
            assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(surface), field);
        }
        JsonObject clipped = systemUi("车外Excellent");
        selected(clipped).getAsJsonObject("clipped_bounds").addProperty("width", 69);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(clipped));
    }

    @Test void partialTreeRequiresACompleteOwnedWindow() throws Exception {
        JsonObject surface = systemUi("车外优");
        surface.addProperty("status", "partial");
        surface.addProperty("complete", false);
        assertEquals("车外优", LocalizationUi.outdoorAirQuality(surface));
        surface.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("read_complete", false);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.outdoorAirQuality(surface));
    }

    @Test void rejectsAmbiguousGradeEvenWhenLabelsAgree() {
        JsonObject surface = systemUi("车外优");
        var duplicate = selected(surface).deepCopy();
        duplicate.addProperty("id", "23");
        surface.getAsJsonArray("nodes").add(duplicate);
        assertThrows(IOException.class, () -> LocalizationUi.outdoorAirQuality(surface));
    }

    @Test void languageHeaderHasToBelongToTheStockLanguageRow() throws Exception {
        JsonObject surface = parse("""
                {"status":"ok","complete":true,"windows":[{"id":"8","package":"com.qinggan.app.setting","read_complete":true}],
                 "nodes":[
                 {"id":"1","window_id":"8","package":"com.qinggan.app.setting","resource_id":"com.qinggan.app.setting:id/display_language_header","present":true,"visible":true},
                 {"id":"22","parent":"1","window_id":"8","package":"com.qinggan.app.setting","resource_id":"com.qinggan.app.setting:id/tv_header_title",
                  "class":"android.widget.TextView","present":true,"visible":true,"text":"Язык","text_redacted":false,
                  "bounds":{"x":22,"y":40,"width":60,"height":20},"clipped_bounds":{"x":22,"y":40,"width":60,"height":20}}]}
                """);
        LocalizationUi.requireLanguageHeader(surface, "ru");
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireLanguageHeader(surface, "zh"));
        surface.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("parent", "unrelated");
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireLanguageHeader(surface, "ru"));
    }

    @Test void wifiRescanFollowsBothLanguageTransitionsInItsOwnWindow() throws Exception {
        var english = wifiRescan("Rescan");
        var russian = wifiRescan("Повторное сканирование");
        LocalizationUi.requireWifiRescan(english, "en");
        LocalizationUi.requireWifiRescan(russian, "ru");
        LocalizationUi.requireWifiRescan(english, "en");
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireWifiRescan(english, "ru"));
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireWifiRescan(russian, "en"));
    }

    @Test void wifiRescanRequiresTheVisibleCompactWifiResourceAndFocusedApplication() {
        var hidden = wifiRescan("Повторное сканирование");
        selected(hidden).addProperty("visible", false);
        var covered = wifiRescan("Повторное сканирование");
        covered.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("input_focused", false);
        var wrongLayout = wifiRescan("Повторное сканирование");
        selected(wrongLayout).addProperty("resource_id",
                "com.qinggan.app.settingnewwork:id/network_compact_bt_rescan_text");
        for (var invalid : new JsonObject[]{hidden, covered, wrongLayout}) {
            assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireWifiRescan(invalid, "ru"));
        }
    }

    private static JsonObject wifiRescan(String label) {
        var sample = parse("""
                {"status":"ok","complete":true,
                 "windows":[{"id":"8","type":1,"package":"com.qinggan.app.settingnewwork",
                             "read_complete":true,"active":true,"input_focused":true}],
                 "nodes":[{"id":"22","window_id":"8","package":"com.qinggan.app.settingnewwork",
                 "resource_id":"com.qinggan.app.settingnewwork:id/network_compact_wifi_rescan_text",
                 "class":"android.widget.TextView","present":true,"visible":true,"text_redacted":false,
                 "bounds":{"x":22,"y":40,"width":260,"height":28},
                 "clipped_bounds":{"x":22,"y":40,"width":260,"height":28}}]}
                """);
        selected(sample).addProperty("text", label);
        return sample;
    }

    private static JsonObject selected(JsonObject surface) { return surface.getAsJsonArray("nodes").get(0).getAsJsonObject(); }

    private static JsonObject parse(String json) { return JsonParser.parseString(json).getAsJsonObject(); }
}
