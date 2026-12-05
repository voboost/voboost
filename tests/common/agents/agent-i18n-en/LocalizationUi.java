package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Reads independently visible stock captions from their owning Android windows. */
public final class LocalizationUi {
    public static final String OUTDOOR_STOCK = "车外优";
    public static final String OUTDOOR_ENGLISH = "车外Excellent";
    public static final String OUTDOOR_RUSSIAN = "车外Отличное";
    public static final String SETTING_NETWORK = "com.qinggan.app.settingnewwork";

    private static final Set<String> TEXT = Set.of("android.widget.TextView");
    private static final Set<String> RADIO = Set.of("android.widget.RadioButton",
            "com.pateo.material.widgets.BoldRadioButton");

    private record Caption(String value, String window, String ancestor, boolean focusedApplication) {}

    private LocalizationUi() {}

    public static String outdoorAirQuality(JsonObject surface) throws IOException {
        String value = caption(surface, "com.qinggan.systemui", "tv_pm_2_5_outcar", null, TEXT).value();
        if (!Set.of(OUTDOOR_STOCK, OUTDOOR_ENGLISH, OUTDOOR_RUSSIAN).contains(value))
            throw new UiEvidence.Unavailable("Outdoor PM2.5 is outside the OEM 0–50 caption branch");
        return value;
    }

    public static void requireLanguageHeader(JsonObject surface, String locale) throws IOException {
        String wanted = switch (locale) {
            case "zh" -> "语言";
            case "en" -> "Language";
            case "ru" -> "Язык";
            default -> throw new IllegalArgumentException("Unsupported observed locale");
        };
        Caption label = caption(surface, SystemLanguagePicker.OWNER, "tv_header_title", "display_language_header", TEXT);
        if (!wanted.equals(label.value()))
            throw new UiEvidence.Unavailable("OEM language row caption differs from independently selected " + locale);
    }

    public static void requireDisconnectedPhone(JsonObject surface, String locale) throws IOException {
        String expectedStatus = switch (locale) {
            case "en" -> "Mobile BT not connected";
            case "ru" -> "Bluetooth телефона не подключен";
            default -> throw new IllegalArgumentException("Phone comparison requires English or Russian");
        };
        Set<String> expectedConnect = "ru".equals(locale)
                ? Set.of("Подключить Bluetooth", "Вкл.Bluetooth") : Set.of("Connect BT");
        String owner = "com.qinggan.bluetoothphone";
        Caption status = caption(surface, owner, "bluetooth_phone_tv", null, TEXT);
        Caption connect = caption(surface, owner, "phone_connect_tv", null, TEXT);
        requireOneFocusedWindow(status, connect, "BluetoothPhone");
        if (!expectedStatus.equals(status.value()) || !expectedConnect.contains(connect.value()))
            throw new UiEvidence.Unavailable("BluetoothPhone captions differ for " + locale + ": "
                    + status.value() + " / " + connect.value());
    }

    public static void requireWifiRescan(JsonObject surface, String locale) throws IOException {
        String expected = switch (locale) {
            case "en" -> "Rescan";
            case "ru" -> "Повторное сканирование";
            default -> throw new IllegalArgumentException("Wi-Fi comparison requires English or Russian");
        };
        var rescan = caption(surface, SETTING_NETWORK, "network_compact_wifi_rescan_text", null, TEXT);
        if (!rescan.focusedApplication() || !expected.equals(rescan.value())) {
            throw new UiEvidence.Unavailable("OEM Wi-Fi Rescan caption differs for " + locale);
        }
    }

    public static void requireVehicleMenu(JsonObject surface, String locale) throws IOException {
        Set<String> driveCaptions = switch (locale) {
            case "en" -> Set.of("Drv pref", "Drv Pref");
            case "ru" -> Set.of("Предпочтения вождения");
            default -> throw new IllegalArgumentException("Vehicle menu comparison requires English or Russian");
        };
        String owner = "com.qinggan.app.vehiclesetting";
        String menu = "rg_main_menu";
        Caption quick = caption(surface, owner, "rb_menu_quick_setting", menu, RADIO);
        Caption drive = caption(surface, owner, "rb_menu_drive_preference", menu, RADIO);
        requireOneFocusedWindow(quick, drive, "Vehicle menu");
        if (!quick.ancestor().equals(drive.ancestor()))
            throw new IOException("Vehicle menu captions must belong to one visible menu");
        if (!"Quick app".equals(quick.value()) || !driveCaptions.contains(drive.value()))
            throw new UiEvidence.Unavailable("Vehicle menu captions differ for " + locale + ": "
                    + quick.value() + " / " + drive.value());
    }

    private static void requireOneFocusedWindow(Caption first, Caption second, String scene) throws IOException {
        if (!first.window().equals(second.window()))
            throw new IOException(scene + " captions must belong to the same window");
        if (!first.focusedApplication() || !second.focusedApplication())
            throw new UiEvidence.Unavailable(scene + " captions are not in the current focused application window");
    }

    private static Caption caption(JsonObject surface, String owner, String resource, String ancestor,
            Set<String> classes) throws IOException {
        if (!Set.of("ok", "partial").contains(text(surface, "status")))
            throw new UiEvidence.Unavailable("Stock UI observation required");
        surface = UiEvidence.readable(surface);
        Map<String, JsonObject> nodes = new HashMap<>();
        for (var item : surface.getAsJsonArray("nodes")) {
            var node = item.getAsJsonObject();
            if (!owner.equals(text(node, "package"))) continue;
            String id = text(node, "id");
            if (id.isBlank() || nodes.put(id, node) != null) throw new IOException("Ambiguous OEM node identity");
        }
        Caption selected = null;
        for (var node : nodes.values()) {
            if (!(owner + ":id/" + resource).equals(text(node, "resource_id"))
                    || !classes.contains(text(node, "class"))
                    || !flag(node, "present", true) || !flag(node, "visible", true)
                    || !flag(node, "text_redacted", false) || !fullBounds(node)) continue;
            String window = text(node, "window_id");
            if (window.isBlank()) continue;
            int ownedWindows = 0;
            boolean focusedApplication = false;
            for (var item : surface.getAsJsonArray("windows")) {
                var row = item.getAsJsonObject();
                if (!window.equals(text(row, "id")) || !owner.equals(text(row, "package"))
                        || !flag(row, "read_complete", true)) continue;
                ownedWindows++;
                JsonElement type = row.get("type");
                focusedApplication = type != null && type.isJsonPrimitive() && "1".equals(type.getAsString())
                        && flag(row, "active", true) && flag(row, "input_focused", true);
            }
            String group = ancestor == null ? "" : ancestorId(node, owner, window, ancestor, nodes);
            if (ownedWindows == 0 || group == null) continue;
            if (ownedWindows != 1 || selected != null) throw new IOException("Ambiguous visible OEM caption");
            selected = new Caption(text(node, "text"), window, group, focusedApplication);
        }
        if (selected == null || selected.value().isBlank())
            throw new UiEvidence.Unavailable("Visible OEM " + resource + " caption unavailable");
        return selected;
    }

    private static String ancestorId(JsonObject node, String owner, String window, String ancestor,
            Map<String, JsonObject> nodes) {
        for (int depth = 0; depth < 16; depth++) {
            node = nodes.get(text(node, "parent"));
            if (node == null || !window.equals(text(node, "window_id"))) return null;
            if ((owner + ":id/" + ancestor).equals(text(node, "resource_id")))
                return flag(node, "visible", true) && flag(node, "present", true) ? text(node, "id") : null;
        }
        return null;
    }

    private static boolean fullBounds(JsonObject node) {
        JsonElement bounds = node.get("bounds");
        if (bounds == null || !bounds.isJsonObject() || !bounds.equals(node.get("clipped_bounds"))) return false;
        for (String dimension : Set.of("width", "height")) {
            JsonElement size = bounds.getAsJsonObject().get(dimension);
            if (size == null || !size.isJsonPrimitive() || !size.getAsJsonPrimitive().isNumber()
                    || size.getAsBigDecimal().signum() <= 0) return false;
        }
        return true;
    }

    private static boolean flag(JsonObject value, String key, boolean expected) {
        var field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isBoolean()
                && field.getAsBoolean() == expected;
    }

    private static String text(JsonObject value, String key) {
        var field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : "";
    }
}
