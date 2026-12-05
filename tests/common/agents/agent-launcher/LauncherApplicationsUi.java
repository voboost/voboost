package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.List;

/** Selects real controls in the OEM Applications contribution. */
public final class LauncherApplicationsUi {
    public static final String OWNER = "com.qinggan.app.setting";
    public static final String FIXTURE_LABEL = "Voboost Fixture";
    public static final List<String> MENU = List.of("Applications", "Приложения", "应用");
    public static final List<String> USER_SECTION = List.of("User applications", "Сторонние приложения", "第三方应用");
    public static final List<String> ORIGINAL_SECTION = List.of("Original applications", "Оригинальные приложения", "原厂应用");
    public static final List<String> GALLERY = List.of("Gallery", "Галерея", "相册", "图库");
    private static final String RESOURCE = OWNER + ":id/";

    private LauncherApplicationsUi() {}

    public record Radio(String id, boolean checked) {}
    public record SectionState(SettingsCheckbox heading, int rows, int checkedRows) {}

    public static String menu(JsonObject surface) throws IOException {
        JsonObject found = node(surface, MENU, "", true);
        return UiEvidence.actionForText(surface, OWNER, text(found, "text"));
    }

    public static SettingsCheckbox checkbox(JsonObject surface, String label, List<String> section) throws IOException {
        JsonObject title = node(surface, List.of(label), "hint_switch_title", true);
        JsonObject heading = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !text(title, "window_id").equals(text(candidate, "window_id"))
                    || !(RESOURCE + "tv_header_title").equals(text(candidate, "resource_id"))
                    || !section.contains(text(candidate, "text"))) continue;
            if (heading != null) throw new IOException("Ambiguous Applications section");
            heading = candidate;
        }
        if (heading == null) throw new UiEvidence.Unavailable("Applications section heading is unavailable: " + section);
        JsonObject module = module(surface, heading);
        JsonObject content = parent(surface, appRow(surface, title));
        if (content != null && module.equals(parent(surface, content))) return SettingsCheckbox.read(surface, label);
        throw new IOException("Applications row does not belong to the expected section: " + label);
    }

    /** The complete short section and its adjacent heading, for recovering a sole collapsed row. */
    public static SectionState sectionState(JsonObject surface, List<String> section) throws IOException {
        JsonObject heading = node(surface, section, "tv_header_title", true);
        SettingsCheckbox header = SettingsCheckbox.readHeader(surface, text(heading, "text"));
        JsonObject module = module(surface, heading);
        int rows = 0;
        int checked = 0;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !text(heading, "window_id").equals(text(candidate, "window_id"))
                    || !(RESOURCE + "hint_switch_title").equals(text(candidate, "resource_id"))) continue;
            JsonObject content = parent(surface, appRow(surface, candidate));
            if (content != null && module.equals(parent(surface, content)) && yes(candidate, "visible")) {
                rows++;
                if (SettingsCheckbox.read(surface, text(candidate, "text")).checked()) checked++;
            }
        }
        // Both headings being visible proves no intervening user row was outside the viewport.
        if (section.equals(USER_SECTION)) node(surface, ORIGINAL_SECTION, "tv_header_title", true);
        return new SectionState(header, rows, checked);
    }

    private static JsonObject module(JsonObject surface, JsonObject title) throws IOException {
        JsonObject inner = parent(surface, title);
        JsonObject module = parent(surface, parent(surface, inner));
        if (inner == null || !(RESOURCE + "rl_title_view").equals(text(inner, "resource_id")) || module == null
                || !"android.widget.LinearLayout".equals(text(module, "class")))
            throw new IOException("Applications section module does not match the OEM header structure");
        return module;
    }

    private static JsonObject appRow(JsonObject surface, JsonObject title) throws IOException {
        JsonObject inner = parent(surface, title);
        JsonObject row = parent(surface, inner);
        if (inner == null || row == null || !"android.widget.RelativeLayout".equals(text(row, "class")))
            throw new UiEvidence.Unavailable("OEM application row is unavailable");
        return row;
    }

    private static JsonObject parent(JsonObject surface, JsonObject node) throws IOException {
        if (node == null || text(node, "parent").isBlank()) return null;
        JsonObject result = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!text(node, "parent").equals(text(candidate, "id"))) continue;
            if (!OWNER.equals(text(candidate, "package")) || !text(node, "window_id").equals(text(candidate, "window_id"))
                    || result != null) throw new IOException("Applications ancestor identity differs");
            result = candidate;
        }
        return result;
    }

    public static String disclosure(JsonObject surface, String label) throws IOException {
        JsonObject title = node(surface, List.of(label), "hint_switch_title", true);
        JsonObject arrow = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !sameParent(title, candidate)
                    || !(RESOURCE + "header_arrow").equals(text(candidate, "resource_id"))
                    || !yes(candidate, "clickable") || !yes(candidate, "visible") || !yes(candidate, "enabled")) continue;
            if (arrow != null) throw new IOException("Ambiguous fixture disclosure arrow");
            arrow = candidate;
        }
        if (arrow == null) throw new UiEvidence.Unavailable("Fixture disclosure arrow is unavailable");
        return text(arrow, "id");
    }

    public static Radio radio(JsonObject surface, List<String> distinctivePeer, List<String> option, boolean fixture)
            throws IOException {
        JsonObject peer = node(surface, distinctivePeer, "", false);
        JsonObject selected = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !sameParent(peer, candidate)
                    || !option.contains(text(candidate, "text")) || !yes(candidate, "checkable")
                    || !yes(candidate, "visible") || !yes(candidate, "enabled")) continue;
            if (selected != null) throw new IOException("Ambiguous Applications radio option");
            selected = candidate;
        }
        if (selected == null) throw new UiEvidence.Unavailable("Applications radio option is unavailable: " + option);
        if (fixture) requireFixtureField(surface, selected);
        JsonElement checked = selected.get("checked");
        if (checked == null || !checked.isJsonPrimitive() || !checked.getAsJsonPrimitive().isBoolean())
            throw new IOException("Applications radio checked state is unavailable");
        return new Radio(text(selected, "id"), checked.getAsBoolean());
    }

    public static String fixtureAction(JsonObject surface, List<String> captions) throws IOException {
        if (!yes(surface, "complete") || !"ok".equals(text(surface, "status")))
            throw new UiEvidence.Unavailable("Complete Applications hierarchy is unavailable");
        JsonObject button = node(surface, captions, "", true);
        requireFixtureField(surface, button);
        if (!yes(button, "clickable")) throw new UiEvidence.Unavailable("Fixed fixture button is not enabled for input");
        return text(button, "id");
    }

    public static boolean fixtureHasPreferences(JsonObject surface, List<String> captions) throws IOException {
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !captions.contains(text(candidate, "text"))) continue;
            try { requireFixtureField(surface, candidate); return true; }
            catch (UiEvidence.Unavailable foreign) { /* Another application's controls are ignored. */ }
        }
        return false;
    }

    /** Validate the exact fixture row owning a dynamic control before any mutation. */
    private static void requireFixtureField(JsonObject surface, JsonObject field) throws IOException {
        JsonObject fixtureTitle = node(surface, List.of(FIXTURE_LABEL), "hint_switch_title", false, false);
        JsonObject fixture = appRow(surface, fixtureTitle);
        if (!text(fixture, "window_id").equals(text(field, "window_id")))
            throw new UiEvidence.Unavailable("Fixed fixture and its application control are not in the same OEM window");
        JsonObject content = parent(surface, fixture);
        if (content == null) throw new UiEvidence.Unavailable("Fixed fixture row container is unavailable");
        JsonObject controlRow = field;
        for (int depth = 0; depth < 6 && controlRow != null; depth++, controlRow = parent(surface, controlRow)) {
            if (content.equals(parent(surface, controlRow))) break;
        }
        if (controlRow == null || !content.equals(parent(surface, controlRow)) || y(controlRow) <= y(fixture))
            throw new UiEvidence.Unavailable("Control has no observed row after the fixed fixture");
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject title = item.getAsJsonObject();
            if (!OWNER.equals(text(title, "package")) || !(RESOURCE + "hint_switch_title").equals(text(title, "resource_id"))) continue;
            JsonObject other = appRow(surface, title);
            if (!sameParent(fixture, other)) continue;
            if (y(other) > y(fixture) && y(other) <= y(controlRow))
                throw new UiEvidence.Unavailable("Control belongs to another application row");
        }
    }

    private static int y(JsonObject node) throws IOException {
        JsonElement bounds = node.get("bounds");
        if (bounds == null || !bounds.isJsonObject()) throw new UiEvidence.Unavailable("Applications control has no geometry");
        var ordinate = bounds.getAsJsonObject().get("y");
        if (ordinate == null || !ordinate.isJsonPrimitive() || !ordinate.getAsJsonPrimitive().isNumber())
            throw new UiEvidence.Unavailable("Applications control has no vertical position");
        try { return ordinate.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException invalid) { throw new IOException("Applications control position is invalid", invalid); }
    }

    private static boolean sameParent(JsonObject a, JsonObject b) {
        return !text(a, "parent").isBlank() && !text(a, "window_id").isBlank()
                && text(a, "parent").equals(text(b, "parent")) && text(a, "window_id").equals(text(b, "window_id"));
    }

    private static JsonObject node(JsonObject surface, List<String> labels, String resource, boolean requireEnabled)
            throws IOException {
        return node(surface, labels, resource, requireEnabled, true);
    }

    private static JsonObject node(JsonObject surface, List<String> labels, String resource, boolean requireEnabled,
            boolean requireVisible) throws IOException {
        JsonObject match = null;
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!OWNER.equals(text(candidate, "package")) || !labels.contains(text(candidate, "text"))
                    || (!resource.isBlank() && !(RESOURCE + resource).equals(text(candidate, "resource_id")))
                    || (requireVisible && !yes(candidate, "visible")) || (requireEnabled && !yes(candidate, "enabled"))) continue;
            if (match != null) throw new IOException("Ambiguous Applications control: " + labels);
            match = candidate;
        }
        if (match == null) throw new UiEvidence.Unavailable("Applications control is unavailable: " + labels);
        return match;
    }

    public static boolean isMenuLabel(JsonObject node) {
        return OWNER.equals(text(node, "package")) && MENU.contains(text(node, "text"));
    }

    private static String text(JsonObject value, String field) {
        JsonElement element = value.get(field);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    private static boolean yes(JsonObject value, String field) {
        JsonElement element = value.get(field);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean();
    }
}
