package ru.voboost.tests.agents;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PhoneCallEvidenceTest {
    @Test
    void outgoingProofRequiresTheNewExactNumberAtThePeerBoundary() throws Exception {
        JsonObject idle = peer(131, "", "4:pbap_contacts", "[]");
        JsonObject dialled = peer(129, "+70000000004", "5:dial", "[\"+70000000004\"]");
        assertTrue(PhoneCallEvidence.peerCall(idle, dialled, "+70000000004", true));
        assertFalse(PhoneCallEvidence.peerCall(idle,
                peer(129, "70000000004", "5:dial", "[\"70000000004\"]"), "+70000000004", true));
        assertFalse(PhoneCallEvidence.peerCall(idle,
                peer(129, "+70000000004", "4:dial", "[\"+70000000004\"]"), "+70000000004", true));
        assertFalse(PhoneCallEvidence.peerCall(idle,
                peer(129, "+70000000004", "5:dial", "[]"), "+70000000004", true));
    }

    @Test
    void acceptsOnlyAnAdvancingGaugeFromTheSameProducer() throws Exception {
        var baseline = PhoneCallEvidence.gauge(gauge(79, 40, 1), "free", "session");
        var current = PhoneCallEvidence.gauge(gauge(79, 42, 1), "free", "session");
        assertTrue(current.follows(baseline));
        assertTrue(current.shows("Павел Орлов"));
        assertFalse(baseline.follows(baseline));
        var replaced = PhoneCallEvidence.gauge(gauge(80, 42, 1), "free", "session");
        assertThrows(IOException.class, () -> replaced.follows(baseline));
    }

    @Test
    void anInvisibleOrCollapsedGaugeTextNodeCannotProveVisibleCallerName() throws Exception {
        var transparent = PhoneCallEvidence.gauge(gauge(79, 42, 0), "free", "session");
        assertFalse(transparent.shows("Павел Орлов"));
        JsonObject collapsed = gauge(79, 42, 1);
        collapsed.getAsJsonObject("cluster").getAsJsonArray("nodes").get(0).getAsJsonObject()
                .getAsJsonObject("properties").getAsJsonObject("actual_width").addProperty("value", 0);
        assertFalse(PhoneCallEvidence.gauge(collapsed, "free", "session").shows("Павел Орлов"));
    }

    private static JsonObject gauge(int producer, int sequence, int opacity) {
        return JsonParser.parseString("""
                {"format":"voyemu.session.ui.v1","profile":"free","session_id":"session","atomic_ui_state":false,
                 "cluster":{"screen":"cluster","source":"qnx.kanzi","selection_coverage":"gauge_node2d_tree",
                 "freshness":"latest_present","complete":true,"status":"ok","qnx_generation":9,"sequence":%d,
                 "observation_id":"9-%d-%d","nodes":[{"visible":true,"properties":{
                     "text":{"status":"ok","value":"Павел Орлов"},"opacity":{"status":"ok","value":%d},
                     "actual_width":{"status":"ok","value":120},"actual_height":{"status":"ok","value":28}
                 }}]}}
                """.formatted(sequence, producer, sequence, opacity)).getAsJsonObject();
    }

    private static JsonObject peer(int state, String number, String event, String outgoing) {
        return JsonParser.parseString("""
                {"session_id":"session","boot_id":"boot","provider_pid":76,"data":{
                  "sequence":%d,"incarnation":"peer","connected":true,"events":["%s"],"outgoing":%s,
                  "call":{"state":%d,"number":"%s","outgoing":%s}
                }}
                """.formatted(state == 131 ? 4 : 5, event, outgoing, state, number, state == 129)).getAsJsonObject();
    }
}
