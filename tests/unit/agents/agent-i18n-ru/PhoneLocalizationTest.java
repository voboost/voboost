package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class PhoneLocalizationTest {
    @Test void readsTheTwoDisconnectedPhoneCaptionsInBothLocales() {
        assertDoesNotThrow(() -> LocalizationUi.requireDisconnectedPhone(
                phone("Mobile BT not connected", "Connect BT"), "en"));
        assertDoesNotThrow(() -> LocalizationUi.requireDisconnectedPhone(
                phone("Bluetooth телефона не подключен", "Подключить Bluetooth"), "ru"));
        assertDoesNotThrow(() -> LocalizationUi.requireDisconnectedPhone(
                phone("Bluetooth телефона не подключен", "Вкл.Bluetooth"), "ru"));
    }

    @Test void rejectsStaleEnglishOrOnlyOneTranslatedCaption() {
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireDisconnectedPhone(
                phone("Mobile BT not connected", "Подключить Bluetooth"), "ru"));
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireDisconnectedPhone(
                phone("Bluetooth телефона не подключен", "Подключить Bluetooth"), "en"));
    }

    @Test void rejectsHiddenClippedOrUnfocusedCaptions() {
        JsonObject hidden = phone("Mobile BT not connected", "Connect BT");
        node(hidden, 0).addProperty("visible", false);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireDisconnectedPhone(hidden, "en"));

        JsonObject clipped = phone("Mobile BT not connected", "Connect BT");
        node(clipped, 1).getAsJsonObject("clipped_bounds").addProperty("width", 100);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireDisconnectedPhone(clipped, "en"));

        JsonObject unfocused = phone("Mobile BT not connected", "Connect BT");
        window(unfocused).addProperty("input_focused", false);
        assertThrows(UiEvidence.Unavailable.class, () -> LocalizationUi.requireDisconnectedPhone(unfocused, "en"));
    }

    @Test void rejectsDuplicateCaptionsAndCaptionsFromDifferentWindows() {
        JsonObject duplicate = phone("Mobile BT not connected", "Connect BT");
        JsonObject extra = node(duplicate, 1).deepCopy();
        extra.addProperty("id", "another-button");
        duplicate.getAsJsonArray("nodes").add(extra);
        assertThrows(IOException.class, () -> LocalizationUi.requireDisconnectedPhone(duplicate, "en"));

        JsonObject separate = phone("Mobile BT not connected", "Connect BT");
        JsonObject other = window(separate).deepCopy();
        other.addProperty("id", "9");
        separate.getAsJsonArray("windows").add(other);
        node(separate, 1).addProperty("window_id", "9");
        assertThrows(IOException.class, () -> LocalizationUi.requireDisconnectedPhone(separate, "en"));
    }

    private static JsonObject phone(String status, String connect) {
        JsonObject surface = JsonParser.parseString("""
                {"status":"ok","complete":true,"windows":[
                  {"id":"8","type":1,"package":"com.qinggan.bluetoothphone",
                   "active":true,"input_focused":true,"read_complete":true}
                ],"nodes":[
                  {"id":"status","window_id":"8","package":"com.qinggan.bluetoothphone",
                   "resource_id":"com.qinggan.bluetoothphone:id/bluetooth_phone_tv",
                   "class":"android.widget.TextView","visible":true,"present":true,"text_redacted":false,
                   "bounds":{"x":25,"y":220,"width":360,"height":60},
                   "clipped_bounds":{"x":25,"y":220,"width":360,"height":60}},
                  {"id":"connect","window_id":"8","package":"com.qinggan.bluetoothphone",
                   "resource_id":"com.qinggan.bluetoothphone:id/phone_connect_tv",
                   "class":"android.widget.TextView","visible":true,"present":true,"text_redacted":false,
                   "bounds":{"x":25,"y":340,"width":380,"height":80},
                   "clipped_bounds":{"x":25,"y":340,"width":380,"height":80}}
                ]}
                """).getAsJsonObject();
        node(surface, 0).addProperty("text", status);
        node(surface, 1).addProperty("text", connect);
        return surface;
    }

    private static JsonObject node(JsonObject surface, int index) {
        return surface.getAsJsonArray("nodes").get(index).getAsJsonObject();
    }

    private static JsonObject window(JsonObject surface) {
        return surface.getAsJsonArray("windows").get(0).getAsJsonObject();
    }
}
