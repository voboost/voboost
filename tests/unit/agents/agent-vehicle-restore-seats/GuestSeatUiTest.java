package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class GuestSeatUiTest {
    @Test void distinguishesTheOemLoginAndDrivingOnlyPanels() throws Exception {
        JsonObject login = surface();
        node(login, "login", "dialog", "login_seat_mirror_rl");
        node(login, "prompt", "login", "seat_login_tip1");
        assertEquals(GuestSeatUi.Panel.LOGIN, GuestSeatUi.panel(login));

        JsonObject driving = surface();
        node(driving, "memory", "dialog", "main_seat_mirror_rl");
        node(driving, "driving", "memory", "location_view1");
        assertEquals(GuestSeatUi.Panel.DRIVING_ONLY, GuestSeatUi.panel(driving));

        node(driving, "second", "memory", "location_view2");
        assertThrows(UiEvidence.Unavailable.class, () -> GuestSeatUi.panel(driving));
        node(driving, "third", "memory", "location_view3");
        assertEquals(GuestSeatUi.Panel.ALL_SLOTS, GuestSeatUi.panel(driving));
    }

    @Test void rejectsMissingWindowCoverageAndSlotOutsideTheMemoryPanel() throws Exception {
        JsonObject surface = surface();
        node(surface, "memory", "dialog", "main_seat_mirror_rl");
        node(surface, "driving", "dialog", "location_view1");
        assertThrows(UiEvidence.Unavailable.class, () -> GuestSeatUi.panel(surface));

        surface.getAsJsonArray("nodes").get(1).getAsJsonObject().addProperty("parent", "memory");
        surface.addProperty("complete", false);
        assertThrows(UiEvidence.Unavailable.class, () -> GuestSeatUi.panel(surface));
    }

    @Test void requiresTheCloseControlToBelongToTheObservedPanel() throws Exception {
        JsonObject surface = surface();
        node(surface, "login", "dialog", "login_seat_mirror_rl");
        node(surface, "prompt", "login", "seat_login_tip1");
        node(surface, "close", "another-owner-window-root", "iv_close");
        assertThrows(UiEvidence.Unavailable.class,
                () -> GuestSeatUi.closeAction(surface, GuestSeatUi.Panel.LOGIN));
        JsonObject control = surface.getAsJsonArray("nodes").get(2).getAsJsonObject();
        control.addProperty("parent", "login");
        control.addProperty("enabled", true);
        control.addProperty("clickable", true);
        control.addProperty("actionable_candidate", true);
        control.add("bounds", control.get("clipped_bounds").deepCopy());
        assertEquals("close", GuestSeatUi.closeAction(surface, GuestSeatUi.Panel.LOGIN));
    }

    private static JsonObject surface() throws Exception {
        return RunFiles.parse("""
                {"status":"ok","complete":true,"windows":[
                  {"id":"17","package":"com.qinggan.app.vehicle","type":1,
                   "active":true,"input_focused":true,"read_complete":true}],"nodes":[]}
                """);
    }

    private static void node(JsonObject surface, String id, String parent, String resource) throws Exception {
        surface.getAsJsonArray("nodes").add(RunFiles.parse("""
                {"id":"%s","parent":"%s","window_id":"17","package":"com.qinggan.app.vehicle",
                 "resource_id":"com.qinggan.app.vehicle:id/%s","present":true,"visible":true,
                 "clipped_bounds":{"width":80,"height":32}}
                """.formatted(id, parent, resource)));
    }
}
