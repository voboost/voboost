package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** Probe the actual OEM language group and its unique checked OEM or generated Russian child; this structural probe does not grant all-owner admission. */
public record SystemLanguagePicker(String language, String english, String chinese, String russian) {
    public static final class Unavailable extends IOException {
        public Unavailable(String reason) { super(reason); }
    }
    public static final String OWNER = "com.qinggan.app.setting";
    public static final String GROUP = OWNER + ":id/display_language_radio_group";
    public String target(String locale) {
        return switch (locale) { case "en" -> english; case "zh" -> chinese; case "ru" -> { if(russian==null)throw new IllegalArgumentException("observed generated Russian contribution required");yield russian; } default -> throw new IllegalArgumentException("EN/ZH/RU required"); };
    }
    public static SystemLanguagePicker read(JsonObject surface) throws IOException {
        JsonObject group = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (OWNER.equals(text(node, "package")) && GROUP.equals(text(node, "resource_id")) && yes(node, "visible")) {
                if (group != null) throw new IOException("ambiguous OEM language group");
                group = node;
            }
        }
        if (group == null) throw new Unavailable("OEM language group unavailable");
        int windows = 0;
        for (JsonElement item : surface.getAsJsonArray("windows")) {
            JsonObject window = item.getAsJsonObject();
            if (text(group, "window_id").equals(text(window, "id")) && OWNER.equals(text(window, "package"))
                    && "1".equals(text(window, "type"))) ++windows;
        }
        if (windows != 1) throw new IOException("OEM language window unavailable");
        String english = null, chinese = null, russian = null, language = null; int checked = 0;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (!inside(surface,node,group))continue;
            if((OWNER+":id/display_language_radio_russian").equals(text(node,"resource_id")))throw new IOException("native Russian picker requires its independently validated adapter");
            if(!yes(node,"visible")||!yes(node,"checkable"))continue;
            String resource = text(node, "resource_id"), id = text(node, "id");
            if (id.isBlank()) throw new IOException("language radio node identity missing");
            if (resource.equals(OWNER + ":id/display_language_radio_english")) {
                if (english != null) throw new IOException("ambiguous English radio"); english = id;
                if (yes(node, "checked")) language = "en";
            }
            if (resource.equals(OWNER + ":id/display_language_radio_chinese")) {
                if (chinese != null) throw new IOException("ambiguous Chinese radio"); chinese = id;
                if (yes(node, "checked")) language = "zh";
            }
            if("Русский".equals(text(node,"text"))) {
                if(!resource.isEmpty()||!yes(node,"enabled")||russian!=null||!text(group,"id").equals(text(node,"parent")))throw new IOException("generated Russian picker child differs from the probed contribution");
                russian=id;if(yes(node,"checked"))language="ru";
            }
            if (yes(node, "checked")) ++checked;
        }
        if (checked == 0 || english == null || chinese == null) throw new Unavailable("OEM language radio transition incomplete");
        if (checked != 1 || language == null)
            throw new IOException("unique checked supported radio unavailable; another language is not a substitute");
        return new SystemLanguagePicker(language, english, chinese, russian);
    }
    /** Validates the rendered horizontal A9 picker, including absence in a complete current window. */
    public static SystemLanguagePicker requireA9Options(JsonObject surface, boolean withRussian) throws IOException {
        surface = UiEvidence.readable(surface);
        SystemLanguagePicker picker = read(surface);
        if (withRussian != (picker.russian() != null))
            throw new UiEvidence.Unavailable(withRussian ? "Russian option is missing from OEM Language"
                    : "Russian option remained visible after disabling the agent");

        JsonObject group = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (OWNER.equals(text(node, "package")) && GROUP.equals(text(node, "resource_id"))
                    && yes(node, "visible")) group = node;
        }
        if (group == null || !yes(group, "present"))
            throw new UiEvidence.Unavailable("OEM language group is not present");
        String windowId = text(group, "window_id");
        int windows = 0;
        for (JsonElement item : surface.getAsJsonArray("windows")) {
            JsonObject window = item.getAsJsonObject();
            if (!windowId.equals(text(window, "id"))) continue;
            if (!OWNER.equals(text(window, "package")) || !"1".equals(text(window, "type"))
                    || !yes(window, "active") || !yes(window, "input_focused") || !yes(window, "read_complete"))
                throw new UiEvidence.Unavailable("The current OEM Language window was not read completely");
            ++windows;
        }
        if (windows != 1) throw new IOException("Ambiguous A9 Language application window");

        java.util.Map<String, RadioBounds> radios = new java.util.HashMap<>();
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (!OWNER.equals(text(node, "package")) || !windowId.equals(text(node, "window_id"))
                    || !text(group, "id").equals(text(node, "parent")) || !yes(node, "checkable")
                    || !yes(node, "visible")) continue;
            if (radios.put(text(node, "id"), RadioBounds.read(node)) != null)
                throw new IOException("Duplicate A9 language choice identity");
        }
        RadioBounds chinese = radios.get(picker.chinese());
        RadioBounds english = radios.get(picker.english());
        RadioBounds russian = radios.get(picker.russian());
        if (radios.size() != (withRussian ? 3 : 2) || chinese == null || english == null
                || !english.follows(chinese) || withRussian && (russian == null || !russian.follows(english)))
            throw new UiEvidence.Unavailable("A9 language options are not fully visible in the expected left-to-right order");
        return picker;
    }

    private record RadioBounds(long left, long top, long right, long bottom) {
        static RadioBounds read(JsonObject node) throws IOException {
            JsonElement rectangle = node.get("bounds");
            if (!yes(node, "present") || !yes(node, "enabled") || rectangle == null || !rectangle.isJsonObject()
                    || !rectangle.equals(node.get("clipped_bounds")))
                throw new UiEvidence.Unavailable("A9 language option is unavailable or clipped");
            JsonObject bounds = rectangle.getAsJsonObject();
            int x = coordinate(bounds, "x"), y = coordinate(bounds, "y");
            int width = coordinate(bounds, "width"), height = coordinate(bounds, "height");
            if (x < 0 || y < 0 || width <= 0 || height <= 0)
                throw new UiEvidence.Unavailable("A9 language option has no visible rectangle");
            return new RadioBounds(x, y, (long) x + width, (long) y + height);
        }

        private static int coordinate(JsonObject bounds, String name) throws IOException {
            try {
                JsonElement value = bounds.get(name);
                if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber())
                    return value.getAsBigDecimal().intValueExact();
            } catch (ArithmeticException | NumberFormatException invalid) {
                throw new IOException("A9 language option rectangle is malformed", invalid);
            }
            throw new IOException("A9 language option rectangle is unavailable");
        }

        boolean follows(RadioBounds previous) {
            return left >= previous.right && top < previous.bottom && previous.top < bottom;
        }
    }

    private static boolean inside(JsonObject surface, JsonObject node, JsonObject group) throws IOException {
        Set<String> seen = new HashSet<>();
        while (true) {
            if (!OWNER.equals(text(node, "package")) || !text(group, "window_id").equals(text(node, "window_id"))) return false;
            String parent = text(node, "parent");
            if (parent.isEmpty()) return false;
            if (!seen.add(parent)) throw new IOException("cyclic language ancestry");
            if (parent.equals(text(group, "id"))) return true;
            JsonObject found = null;
            for (JsonElement item : surface.getAsJsonArray("nodes")) {
                JsonObject candidate = item.getAsJsonObject();
                if (parent.equals(text(candidate, "id"))) {
                    if (found != null) throw new IOException("ambiguous language ancestor"); found = candidate;
                }
            }
            if (found == null) return false;
            node = found;
        }
    }
    private static String text(JsonObject object, String key) { JsonElement value = object.get(key); return value != null && value.isJsonPrimitive() ? value.getAsString() : ""; }
    private static boolean yes(JsonObject object, String key) { JsonElement value = object.get(key); return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean(); }
}
