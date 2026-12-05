package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.Optional;

/** Startup mutation presentation observed independently of the daemon's desired state and log. */
public final class SettingsMutationUi {
    private static final String OWNER = "com.qinggan.app.setting";

    private SettingsMutationUi() {}

    public enum Stage { WAITING_FOR_PENDING, PENDING, RESTORED }

    public static Stage stage(StartupControls initial, String requested, boolean pendingSeen,
            StartupControls current) throws IOException {
        if (!initial.language().equals(current.language()))
            throw new IOException("Settings startup language changed during the rejected mutation");
        if (requested.equals(current.selected())) return Stage.PENDING;
        if (initial.selected().equals(current.selected()))
            return pendingSeen ? Stage.RESTORED : Stage.WAITING_FOR_PENDING;
        throw new IOException("Settings checked a startup mode other than the requested or confirmed one");
    }

    /** Copy expected for the no-ACK timeout in the existing startup mutation lock fixture. */
    public static String timeoutMessage(String language) throws IOException {
        return switch (language) {
            case "en" -> "Startup mode: save setting — the service did not confirm saving within 10 seconds. "
                    + "The setting may have been saved; check its state.";
            case "ru" -> "Режим запуска: сохранение настройки — служба не подтвердила сохранение за 10 секунд. "
                    + "Настройка могла сохраниться; проверьте её состояние.";
            case "zh" -> "启动方式: 保存设置 — 服务在10秒内未确认保存。设置可能已保存，请检查其状态。";
            default -> throw new IOException("Exact Settings startup timeout copy is unavailable for " + language);
        };
    }

    public static boolean hasToastCoverage(JsonObject surface) {
        return "primary".equals(text(surface, "screen"))
                && "api28_default_display".equals(text(surface, "scope"))
                && number(surface.get("display_id"), 0)
                && "ok".equals(text(surface, "status")) && flag(surface, "complete", true);
    }

    /** OEM DelayDialog is a separate, unfocused, undefined-type Accessibility window on Free A9. */
    public static Optional<String> toast(JsonObject observed, String message) throws IOException {
        if (!hasToastCoverage(observed)) return Optional.empty();
        JsonObject surface = UiEvidence.readable(observed);
        String found = null;
        for (JsonElement windowItem : surface.getAsJsonArray("windows")) {
            JsonObject window = windowItem.getAsJsonObject();
            String id = text(window, "id");
            if (id.isBlank() || !OWNER.equals(text(window, "package"))
                    || !"accessibility_window_id_and_metadata".equals(text(window, "identity_basis"))
                    || !number(window.get("type"), -1) || !flag(window, "read_complete", true)
                    || !flag(window, "active", false) || !flag(window, "input_focused", false)) continue;
            for (JsonElement nodeItem : surface.getAsJsonArray("nodes")) {
                JsonObject node = nodeItem.getAsJsonObject();
                if (!visibleNode(node, id, "infoContent", "android.widget.TextView")
                        || !message.equals(text(node, "text")) || !flag(node, "text_redacted", false)
                        || !positiveBounds(node.get("clipped_bounds"))) continue;
                String parent = text(node, "parent");
                long roots = surface.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(root -> parent.equals(text(root, "id"))
                                && visibleNode(root, id, "rootView", "android.widget.RelativeLayout"))
                        .count();
                if (roots != 1) continue;
                if (found != null) throw new IOException("Settings timeout notification window is ambiguous");
                found = id;
            }
        }
        return Optional.ofNullable(found);
    }

    public static boolean dismissed(JsonObject observed, String window) {
        if (!hasToastCoverage(observed)) return false;
        return observed.getAsJsonArray("windows").asList().stream().map(JsonElement::getAsJsonObject)
                .noneMatch(candidate -> window.equals(text(candidate, "id")));
    }

    private static boolean visibleNode(JsonObject node, String window, String resource, String widget) {
        return !text(node, "id").isBlank() && window.equals(text(node, "window_id"))
                && OWNER.equals(text(node, "package")) && (OWNER + ":id/" + resource).equals(text(node, "resource_id"))
                && widget.equals(text(node, "class")) && flag(node, "present", true) && flag(node, "visible", true);
    }

    private static boolean positiveBounds(JsonElement value) {
        if (value == null || !value.isJsonObject()) return false;
        JsonObject bounds = value.getAsJsonObject();
        return positive(bounds.get("width")) && positive(bounds.get("height"));
    }

    private static boolean positive(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && value.getAsDouble() > 0;
    }

    private static boolean number(JsonElement value, int expected) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Integer.toString(expected).equals(value.getAsString());
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    private static boolean flag(JsonObject object, String key, boolean expected) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean() == expected;
    }
}
