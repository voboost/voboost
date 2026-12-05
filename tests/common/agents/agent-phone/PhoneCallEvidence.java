package ru.voboost.tests.agents;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import ru.voboost.voyemu.UiEvidence;

/** Correlates the synthetic peer and the separate Android and Gauge call consumers. */
public final class PhoneCallEvidence {
    private static final String OWNER = "com.qinggan.bluetoothphone";
    private static final String RESOURCE = OWNER + ":id/";

    private PhoneCallEvidence() {}

    public static boolean peerCall(JsonObject before, JsonObject after, String number, boolean outgoing)
            throws IOException {
        JsonObject prior = object(before, "data"), current = object(after, "data");
        requireSamePeer(before, after);
        JsonObject call = object(current, "call");
        if (integer(object(prior, "call"), "state") != 131 || !yes(current, "connected"))
            throw new IOException("the correlated synthetic peer did not start idle and stay connected");
        if (!number.equals(text(call, "number")) || integer(call, "state") != (outgoing ? 129 : 130)
                || !booleanIs(call, "outgoing", outgoing)) return false;
        String wantedEvent = outgoing ? "dial" : "incoming";
        long previous = integer(prior, "sequence"), latest = integer(current, "sequence");
        long count = 0;
        for (JsonElement element : current.getAsJsonArray("events")) {
            String event = element.getAsString();
            if (!event.endsWith(":" + wantedEvent)) continue;
            long seq = Long.parseLong(event.substring(0, event.indexOf(':')));
            if (seq > previous && seq <= latest) count++;
        }
        if (count != 1) return false;
        return !outgoing || oneNewOutgoing(prior, current, number);
    }

    public static void requireSamePeer(JsonObject before, JsonObject after) throws IOException {
        JsonObject prior = object(before, "data"), current = object(after, "data");
        String incarnation = text(prior, "incarnation");
        if (incarnation.isEmpty() || !incarnation.equals(text(current, "incarnation"))
                || !text(before, "session_id").equals(text(after, "session_id"))
                || !text(before, "boot_id").equals(text(after, "boot_id"))
                || integer(before, "provider_pid") != integer(after, "provider_pid"))
            throw new IOException("the synthetic peer changed session, boot, process, or incarnation");
    }

    private static boolean oneNewOutgoing(JsonObject before, JsonObject after, String number) {
        var prior = before.getAsJsonArray("outgoing");
        var current = after.getAsJsonArray("outgoing");
        if (prior.size() >= 32 || current.size() != prior.size() + 1
                || !number.equals(current.get(prior.size()).getAsString())) return false;
        for (int index = 0; index < prior.size(); index++) {
            if (!prior.get(index).equals(current.get(index))) return false;
        }
        return true;
    }

    public static boolean androidName(JsonObject tree, String expected) throws IOException {
        JsonObject surface = UiEvidence.readable(UiEvidence.surface(tree, "primary"));
        if (!"ok".equals(text(surface, "status")) || !yes(surface, "complete")) return false;
        Map<String, JsonObject> nodes = new HashMap<>();
        for (JsonElement item : surface.getAsJsonArray("nodes")) {
            JsonObject node = item.getAsJsonObject();
            if (OWNER.equals(text(node, "package")) && yes(node, "present")) {
                String id = text(node, "id");
                if (id.isEmpty() || nodes.put(id, node) != null)
                    throw new IOException("ambiguous OEM Phone window node");
            }
        }
        return nodes.values().stream().anyMatch(node -> yes(node, "visible")
                && expected.equals(text(node, "text"))
                && "android.widget.TextView".equals(text(node, "class"))
                && positive(object(node, "clipped_bounds"), "width")
                && positive(object(node, "clipped_bounds"), "height")
                && (belongsTo(node, nodes, "tv_callin_fullname", "ll_callin")
                    || belongsTo(node, nodes, "tv_name", "callin_rl")));
    }

    private static boolean belongsTo(JsonObject node, Map<String, JsonObject> nodes, String resource, String ancestor) {
        if (!(RESOURCE + resource).equals(text(node, "resource_id"))) return false;
        String window = text(node, "window_id");
        for (int i = 0; i < nodes.size(); i++) {
            node = nodes.get(text(node, "parent"));
            if (node == null || !window.equals(text(node, "window_id"))) return false;
            if ((RESOURCE + ancestor).equals(text(node, "resource_id"))) return yes(node, "visible");
        }
        return false;
    }

    public record Gauge(JsonObject slot, String generation, String producer, long sequence) {
        public boolean shows(String expected) {
            for (JsonElement value : slot.getAsJsonArray("nodes")) {
                JsonObject node = value.getAsJsonObject();
                JsonObject properties = object(node, "properties");
                JsonObject label = object(properties, "text");
                if (yes(node, "visible") && "ok".equals(text(label, "status"))
                        && expected.equals(text(label, "value"))
                        && positiveProperty(properties, "actual_width")
                        && positiveProperty(properties, "actual_height")
                        && positiveProperty(properties, "opacity")) return true;
            }
            return false;
        }

        public boolean follows(Gauge prior) throws IOException {
            if (!prior.generation.equals(generation) || !prior.producer.equals(producer)
                    || sequence < prior.sequence) throw new IOException("QNX Gauge source changed during the call");
            return sequence > prior.sequence;
        }
    }

    public static Gauge gauge(JsonObject result, String profile, String session) throws IOException {
        if (!"voyemu.session.ui.v1".equals(text(result, "format")) || !profile.equals(text(result, "profile"))
                || !session.equals(text(result, "session_id")) || !booleanIs(result, "atomic_ui_state", false))
            throw new IOException("cluster UI observation differs from the owned session");
        JsonObject cluster = object(result, "cluster");
        if (!"cluster".equals(text(cluster, "screen")) || !"ok".equals(text(cluster, "status"))
                || !yes(cluster, "complete") || !"qnx.kanzi".equals(text(cluster, "source"))
                || !"gauge_node2d_tree".equals(text(cluster, "selection_coverage"))
                || !"latest_present".equals(text(cluster, "freshness")))
            throw new UiEvidence.Unavailable("fresh, complete QNX Gauge tree unavailable");
        long generation = integer(cluster, "qnx_generation"), seq = integer(cluster, "sequence");
        String observation = text(cluster, "observation_id");
        if (generation < 1 || seq < 1 || !observation.matches(generation + "-[1-9][0-9]*-" + seq))
            throw new IOException("invalid QNX Gauge generation, producer, or sequence");
        return new Gauge(cluster, Long.toString(generation), observation.split("-")[1], seq);
    }

    private static JsonObject object(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
    }

    private static String text(JsonObject o, String key) {
        JsonElement value = o.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : "";
    }

    private static long integer(JsonObject o, String key) throws IOException {
        JsonElement value = o.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                || !value.getAsString().matches("0|[1-9][0-9]{0,18}"))
            throw new IOException("invalid integer in phone evidence: " + key);
        try {
            return value.getAsLong();
        } catch (NumberFormatException invalid) {
            throw new IOException("out-of-range integer in phone evidence: " + key, invalid);
        }
    }

    private static boolean yes(JsonObject o, String key) {
        return booleanIs(o, key, true);
    }

    private static boolean booleanIs(JsonObject o, String key, boolean expected) {
        JsonElement value = o.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean() == expected;
    }

    private static boolean positiveProperty(JsonObject properties, String name) {
        JsonObject property = object(properties, name);
        return "ok".equals(text(property, "status")) && positive(property, "value");
    }

    private static boolean positive(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Double.isFinite(value.getAsDouble()) && value.getAsDouble() > 0;
    }
}
