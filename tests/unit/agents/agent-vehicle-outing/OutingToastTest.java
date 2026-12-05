package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class OutingToastTest {
    @Test
    void readsExactPreviousModeFromTheOemDelayDialogBetweenActualCanReadings() throws Exception {
        var toast = OutingToast.require(tree("高能"), can(4, 10), can(3, 20), can(3, 40), 3, "zh");
        assertEquals("高能", toast.message());
        assertEquals("secondary", toast.screen());
        assertEquals("toast", toast.window());
    }

    @Test
    void rejectsComfortAndLabelsFromAnotherLocale() throws Exception {
        for (String wrong : new String[] {"舒适", "Perf", "高能模式", " 高能"}) {
            assertThrows(IOException.class, () ->
                    OutingToast.require(tree(wrong), can(4, 10), can(3, 20), can(3, 40), 3, "zh"));
        }
    }

    @Test
    void rejectsUnconfirmedOrRevertedActualMode() throws Exception {
        assertThrows(IOException.class, () ->
                OutingToast.require(tree("高能"), can(4, 10), can(4, 20), can(3, 40), 3, "zh"));
        assertThrows(IOException.class, () ->
                OutingToast.require(tree("高能"), can(4, 10), can(3, 20), can(2, 40), 3, "zh"));
    }

    @Test
    void rejectsAnOemLookingToastFromAnotherWindowOrBoot() throws Exception {
        JsonObject foreign = tree("高能");
        foreign.getAsJsonArray("screens").get(1).getAsJsonObject().getAsJsonArray("windows").get(0)
                .getAsJsonObject().addProperty("package", "fixture");
        assertThrows(IOException.class, () ->
                OutingToast.require(foreign, can(4, 10), can(3, 20), can(3, 40), 3, "zh"));

        JsonObject stale = tree("高能");
        stale.addProperty("boot_id", "old-boot");
        assertThrows(IOException.class, () ->
                OutingToast.require(stale, can(4, 10), can(3, 20), can(3, 40), 3, "zh"));
    }

    @Test
    void rejectsAHiddenOrRedactedDialogAndAnObservationBeforeTheCanTransition() throws Exception {
        JsonObject hidden = tree("高能");
        hidden.getAsJsonArray("screens").get(1).getAsJsonObject().getAsJsonArray("nodes").get(1)
                .getAsJsonObject().addProperty("visible", false);
        assertThrows(IOException.class, () ->
                OutingToast.require(hidden, can(4, 10), can(3, 20), can(3, 40), 3, "zh"));

        JsonObject redacted = tree("高能");
        redacted.getAsJsonArray("screens").get(1).getAsJsonObject().getAsJsonArray("nodes").get(1)
                .getAsJsonObject().addProperty("text_redacted", true);
        assertThrows(IOException.class, () ->
                OutingToast.require(redacted, can(4, 10), can(3, 20), can(3, 40), 3, "zh"));

        assertThrows(IOException.class, () ->
                OutingToast.require(tree("高能"), can(4, 10), can(3, 30), can(3, 40), 3, "zh"));
    }

    @Test
    void rejectsSnapshotFromInsideAnUnfinishedCanRead() throws Exception {
        assertThrows(IOException.class, () ->
                OutingToast.require(tree("高能"), can(4, 10), can(3, 20), can(3, 32), 3, "zh"));
    }

    private static VehicleCan.PowerSnapshot can(int mode, int started) throws IOException {
        JsonObject raw = RunFiles.parse("""
            {"values":{"vehicle_state.DRIVING_MODE_SET":{
                "raw":%d,"status":"observed","basis":"ICanBusService.getVehicleState"}},
             "host_interval":{"domain":"host.steady","clock_id":"host.steady:session",
                              "start_ns":"%d","end_ns":"%d"}}
            """.formatted(mode, started, started + 3));
        return new VehicleCan.PowerSnapshot("boot", "session", "can-source", 99, "1",
                Integer.toString(started), "1", 1, raw);
    }

    private static JsonObject tree(String text) throws IOException {
        return RunFiles.parse("""
            {"format":"voyemu.ui.v1","source":"android.ui","boot_id":"boot","session_id":"session",
             "observation_id":"ui-reading","source_instance":"observer",
             "host_interval":{"clock_domain":"host.steady","clock_id":"session",
                              "start_ns":"25","end_ns":"34"},
             "screens":[
                {"screen":"primary","status":"partial","scope":"all_attached","display_id":0,
                 "source":"api28_viewserver_dump_wm_text_v1","nodes":[],"windows":[]},
                {"screen":"secondary","status":"ok","scope":"all_attached","display_id":1,
                 "source":"api28_viewserver_dump_wm_text_v1","windows":[{
                    "id":"toast","source":"viewserver_legacy_dump","package":"com.qinggan.app.vehicle",
                    "type":2113,"display_id":1,"read_complete":true}],
                 "nodes":[
                    {"id":"delayed","window_id":"toast","package":"com.qinggan.app.vehicle",
                     "resource_id":"com.qinggan.app.vehicle:id/rootView","visible":true,"present":true},
                    {"id":"content","parent":"delayed","window_id":"toast",
                     "package":"com.qinggan.app.vehicle","resource_id":"com.qinggan.app.vehicle:id/infoContent",
                     "class":"android.widget.TextView","visible":true,"present":true,"text_redacted":false,
                     "clipped_bounds":{"x":30,"y":40,"width":50,"height":50},"text":"%s"},
                    {"id":"animation","parent":"delayed","window_id":"toast","package":"com.qinggan.app.vehicle",
                     "resource_id":"com.qinggan.app.vehicle:id/anim","class":"android.widget.TextView",
                     "present":true}]
                }]}
            """.formatted(text));
    }
}

