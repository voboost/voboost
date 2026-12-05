package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class LauncherWindowUiTest {
    private static final String WINDOW = """
            {"id":"fixture","package":"ru.voboost.tests.launcherfixture","type":1,
             "input_focused":true,"read_complete":true,"bounds":{"x":141,"y":49,"width":1779,"height":671}}
            """;

    @Test void derivesTheThreeAreasFromFreshNativeBarGeometry() throws Exception {
        JsonObject screen = RunFiles.parse("""
                {"width":1920,"height":720,"windows":[
                  {"package":"com.qinggan.app.launcher","title":"MainScreenNavigationBar","type":2110,
                   "read_complete":true,"bounds":{"x":0,"y":0,"width":141,"height":720}},
                  {"package":"com.qinggan.systemui","title":"StatusBar1","type":2118,
                   "read_complete":true,"bounds":{"x":0,"y":0,"width":1920,"height":49}}
                ]}
                """);
        var expected = LauncherWindowUi.areas(screen);
        assertEquals(new LauncherWindowUi.Area(141, 49, 1779, 671), expected.fit());
        assertEquals(new LauncherWindowUi.Area(141, 0, 1779, 720), expected.leftInset());
        assertEquals(new LauncherWindowUi.Area(0, 0, 1920, 720), expected.fullscreen());
        screen.getAsJsonArray("windows").remove(1);
        assertThrows(UiEvidence.Unavailable.class, () -> LauncherWindowUi.areas(screen));
    }

    @Test void rejectsStaleApplicationOrMismatchedWindowEvenIfTheCaptionMatches() throws Exception {
        JsonObject screen = RunFiles.parse("""
                {"status":"ok","complete":true,"width":1920,"height":720,"windows":[%s],"nodes":[
                  {"id":"probe","package":"ru.voboost.tests.launcherfixture","window_id":"fixture",
                   "present":true,"visible":true,"class":"android.widget.TextView",
                   "text":"Voboost launcher test fixture | process=18c5b6b8-9166-4406-a231-38c29a015743 | dpi=210 | orientation=2 | locales=ru-RU,en-US | decor=141,49,1779,671"}
                ]}
                """.formatted(WINDOW));
        var sample = LauncherWindowUi.sample(screen);
        assertEquals(210, sample.density());
        assertEquals("ru-RU,en-US", sample.locales());
        sample.requireLiveChange(sample, 210, new LauncherWindowUi.Area(141, 49, 1779, 671));
        var marker = screen.getAsJsonArray("nodes").get(0).getAsJsonObject();
        String original = marker.get("text").getAsString();
        marker.addProperty("text", original.replace("18c5b6b8-9166-4406-a231-38c29a015743",
                "f7f2b792-9db1-433f-b994-8f91545939fe"));
        var replacement = LauncherWindowUi.sample(screen);
        assertThrows(IOException.class, () -> replacement.requireLiveChange(sample, 210, sample.area()));
        marker.addProperty("text", original.replace("decor=141,49", "decor=0,49"));
        assertThrows(IOException.class, () -> LauncherWindowUi.sample(screen));
    }

    @Test void preservesActivityManagerLocalePriorityAndRegionalVariants() throws Exception {
        assertEquals("ru-RU,zh-Hant-TW,en-US", LauncherWindowUi.systemLocaleList(
                "mcc460-mnc01-ru-rRU,b+zh+Hant+TW,en-rUS-ldltr-sw720dp-w1920dp-land-mdpi-v28"));
        assertThrows(UiEvidence.Unavailable.class, () -> LauncherWindowUi.systemLocaleList(
                "mcc460-ldltr-sw720dp-w1920dp-land-mdpi-v28"));
    }
}
