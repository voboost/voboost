package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

/** Actual package window geometry and resource configuration from the first-party fixture. */
public final class LauncherWindowUi {
    public static final String PACKAGE = "ru.voboost.tests.launcherfixture";
    private static final Pattern PROBE = Pattern.compile(
            "Voboost launcher test fixture \\| process=([0-9a-f-]{36}) \\| dpi=([0-9]{1,4})"
            + " \\| orientation=([0-9]) \\| locales=([A-Za-z0-9,-]{1,240})"
            + " \\| decor=([0-9]{1,5}),([0-9]{1,5}),([0-9]{1,5}),([0-9]{1,5})");
    private static final Pattern AM_LOCALES = Pattern.compile(
            "^(?:mcc[0-9]{1,5}-)?(?:mnc[0-9]{1,5}-)?(.+?)-ld(?:ltr|rtl)(?:-|$)");
    private static final Pattern LOCALE = Pattern.compile("([a-z]{2,3})(?:-r([A-Z]{2}|[0-9]{3}))?");
    private static final Pattern BCP47 = Pattern.compile("b\\+[a-z]{2,3}(?:\\+[A-Za-z0-9]{2,8})+");

    private LauncherWindowUi() {}

    public record Area(int x, int y, int width, int height) {
        boolean inside(Area display) {
            return x >= 0 && y >= 0 && width > 0 && height > 0
                    && (long) x + width <= display.width() && (long) y + height <= display.height();
        }
    }

    public record Areas(Area fullscreen, Area leftInset, Area fit) {}

    public record Sample(String process, int density, int orientation, String locales, Area area) {
        public void requireLiveChange(Sample before, int wantedDensity, Area wantedArea) throws IOException {
            if (!process.equals(before.process())) throw new IOException("Launcher fixture process restarted");
            if (orientation != 2 || density != wantedDensity || !wantedArea.equals(area))
                throw new IOException("Launcher fixture orientation, DPI or geometry differs: " + this);
        }
    }

    public static Areas areas(JsonObject screen) throws IOException {
        Area full = display(screen);
        Area dock = bar(screen, 2110, "com.qinggan.app.launcher", "MainScreenNavigationBar");
        Area status = bar(screen, 2118, "com.qinggan.systemui", "StatusBar1");
        if (!dock.inside(full) || dock.x() != 0 || dock.y() != 0 || dock.height() != full.height()
                || dock.width() == full.width() || !status.inside(full) || status.y() != 0
                || status.x() > dock.width() || status.x() + status.width() != full.width()
                || status.height() == full.height())
            throw new UiEvidence.Unavailable("Current OEM dock or status area is unavailable");
        return new Areas(full, new Area(dock.width(), 0, full.width() - dock.width(), full.height()),
                new Area(dock.width(), status.height(), full.width() - dock.width(), full.height() - status.height()));
    }

    private static Area bar(JsonObject screen, int type, String owner, String title) throws IOException {
        Area match = null;
        for (JsonElement item : screen.getAsJsonArray("windows")) {
            JsonObject window = item.getAsJsonObject();
            if (integer(window, "type") != type || !owner.equals(text(window, "package"))
                    || !title.equals(text(window, "title")) || !yes(window, "read_complete")) continue;
            if (match != null) throw new IOException("Ambiguous OEM bar: " + title);
            match = bounds(window);
        }
        if (match == null) throw new UiEvidence.Unavailable("Current OEM bar is unavailable: " + title);
        return match;
    }

    public static Sample sample(JsonObject screen) throws IOException {
        if (!"ok".equals(text(screen, "status")) || !yes(screen, "complete"))
            throw new UiEvidence.Unavailable("Complete fixture hierarchy is unavailable");
        JsonObject window = null;
        for (JsonElement item : screen.getAsJsonArray("windows")) {
            JsonObject candidate = item.getAsJsonObject();
            if (!PACKAGE.equals(text(candidate, "package")) || integer(candidate, "type") != 1
                    || !yes(candidate, "read_complete") || !yes(candidate, "input_focused")) continue;
            if (window != null) throw new IOException("Ambiguous focused fixture window");
            window = candidate;
        }
        if (window == null) throw new UiEvidence.Unavailable("Focused Launcher fixture window is unavailable");
        Sample result = null;
        for (JsonElement item : screen.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (!PACKAGE.equals(text(node, "package")) || !text(window, "id").equals(text(node, "window_id"))
                    || !"android.widget.TextView".equals(text(node, "class")) || !yes(node, "present")
                    || !yes(node, "visible") || yes(node, "text_redacted")) continue;
            var match = PROBE.matcher(text(node, "text"));
            if (!match.matches()) continue;
            if (result != null) throw new IOException("Ambiguous fixture configuration caption");
            var decor = new Area(number(match, 5), number(match, 6), number(match, 7), number(match, 8));
            if (!decor.inside(display(screen)) || !decor.equals(bounds(window)))
                throw new UiEvidence.Unavailable("Fixture decor and independent SDK window geometry disagree");
            result = new Sample(match.group(1), number(match, 2), number(match, 3), match.group(4), decor);
        }
        if (result == null) throw new UiEvidence.Unavailable("Fixture configuration caption is unavailable");
        return result;
    }

    /** ActivityManager's independent resource configuration in the order sent to Android apps. */
    public static String systemLocaleList(String configuration) throws IOException {
        var prefix = AM_LOCALES.matcher(configuration);
        if (!prefix.find()) throw new UiEvidence.Unavailable("ActivityManager LocaleList qualifiers are unavailable");
        var tags = new ArrayList<String>();
        for (String qualified : prefix.group(1).split(",", -1)) {
            var simple = LOCALE.matcher(qualified);
            if (simple.matches()) {
                String region = simple.group(2);
                tags.add(simple.group(1) + (region == null ? "" : "-" + region));
            } else if (BCP47.matcher(qualified).matches()) {
                tags.add(Locale.forLanguageTag(qualified.substring(2).replace('+', '-')).toLanguageTag());
            } else throw new UiEvidence.Unavailable("ActivityManager LocaleList qualifier is unavailable: " + qualified);
        }
        return String.join(",", tags);
    }

    private static Area display(JsonObject screen) throws IOException {
        int width = integer(screen, "width"), height = integer(screen, "height");
        if (width < 1 || height < 1) throw new UiEvidence.Unavailable("SDK display geometry is unavailable");
        return new Area(0, 0, width, height);
    }

    private static Area bounds(JsonObject node) throws IOException {
        JsonElement value = node.get("bounds");
        if (value == null || !value.isJsonObject()) throw new UiEvidence.Unavailable("Window bounds are unavailable");
        JsonObject area = value.getAsJsonObject();
        return new Area(integer(area, "x"), integer(area, "y"), integer(area, "width"), integer(area, "height"));
    }

    private static int number(java.util.regex.Matcher value, int field) { return Integer.parseInt(value.group(field)); }

    private static int integer(JsonObject value, String field) {
        JsonElement element = value.get(field);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) return -1;
        try { return element.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException invalid) { return -1; }
    }

    private static String text(JsonObject value, String field) {
        JsonElement element = value.get(field);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : "";
    }

    private static boolean yes(JsonObject value, String field) {
        JsonElement element = value.get(field);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()
                && element.getAsBoolean();
    }
}
