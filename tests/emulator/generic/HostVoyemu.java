package ru.voboost.voyemu;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ru.voboost.tests.RunFiles;

/**
 * Substitute Voyemu API process for host regressions: it journals requests, runs the session lifecycle and answers
 * the retained-receipt lookups with which the runner reconciles a start or a stop. No guest, disk or emulator exists.
 *
 * <p>Every {@code session.start} receives a new session and remembers the machine digest it reports, so a later
 * lookup returns the digest Voyemu stated for that session and not the digest of a newer instance.
 */
public final class HostVoyemu implements VoyemuClient.Transport {
    /** Which machine digest a session started from now on reports. */
    public enum Digest { MANIFEST, FIXED, NONE }
    public final Path machine;
    public final String profile;
    /** {@link Digest#MANIFEST} reports the digest of the manifest now at the path, as the real Voyemu does. */
    public Digest digest = Digest.MANIFEST;
    /** The reported digest under {@link Digest#FIXED}. */
    public String fixedDigest;
    /** Whether {@code session.status} reports the current session as stopped. */
    public boolean stopped;
    /** Whether a stop receipt carries a verified cleanup. */
    public boolean verifiedCleanup = true;
    /** Every operation the runner sent, in order. */
    public final List<String> ops = new ArrayList<>();
    /** Original mutation requests by request id: what Voyemu retained for {@code operation.get}. */
    public final Map<String, JsonObject> retained = new HashMap<>();

    private final Map<String, JsonObject> started = new HashMap<>();
    private String session, ownership;
    private int sequence;

    public HostVoyemu(Path machine, String profile) {
        this.machine = machine;
        this.profile = profile;
    }

    /** The digest Voyemu states for a session it starts now, or null when the receipt carries none. */
    public String reportedDigest() throws IOException {
        return switch (digest) {
            case MANIFEST -> MachineInstance.current(machine).manifestSha256();
            case FIXED -> fixedDigest;
            case NONE -> null;
        };
    }

    public VoyemuClient client() { return new VoyemuClient(this); }

    public String session() { return session; }

    /** The JSON envelope of one successful Voyemu reply. */
    public static JsonObject envelope(JsonObject request, JsonObject result) {
        JsonObject response = new JsonObject();
        response.addProperty("schema", 1);
        response.add("request_id", request.get("request_id"));
        response.addProperty("operation_id", "c".repeat(32));
        response.addProperty("ok", true);
        response.addProperty("elapsed_ms", 0);
        response.add("result", result.deepCopy());
        return response;
    }

    @Override public VoyemuClient.ProcessResult execute(String bytes, Duration timeout) throws IOException {
        JsonObject request = RunFiles.parse(bytes);
        String op = request.get("op").getAsString();
        String id = request.get("request_id").getAsString();
        ops.add(op);
        switch (op) {
            case "info":
                return reply(envelope(request, RunFiles.parse("{\"api\":\"voyemu.test\",\"schema\":1}")));
            case "profile.get":
                return reply(envelope(request, RunFiles.parse("{\"id\":\"" + request.get("profile").getAsString() + "\"}")));
            case "session.start": {
                retained.put(id, request.deepCopy());
                session = String.format("%032x", 0x5000 + ++sequence);
                ownership = String.format("%032x", 0x6000 + sequence);
                JsonObject result = startedBody(reportedDigest());
                started.put(id, result);
                return reply(envelope(request, result));
            }
            case "session.status": {
                JsonObject result = RunFiles.parse("{\"session_id\":\"" + session + "\",\"ok\":true,\"stopped\":"
                        + stopped + ",\"android_pid\":100,\"qnx_pid\":200}");
                result.addProperty("machine", machine.getFileName().toString());
                result.addProperty("machine_seed", machine.toString());
                addDigest(result, reportedDigest());
                return reply(envelope(request, result));
            }
            case "session.stop": {
                retained.put(id, request.deepCopy());
                stopped = true;
                return reply(envelope(request, stopBody(request.getAsJsonObject("session").get("id").getAsString())));
            }
            case "operation.get": {
                String target = request.getAsJsonObject("target").get("request_id").getAsString();
                JsonObject original = retained.get(target);
                JsonObject body = "session.start".equals(original.get("op").getAsString())
                        ? started.get(target) : stopBody(original.getAsJsonObject("session").get("id").getAsString());
                JsonObject record = new JsonObject();
                record.addProperty("status", "terminal");
                record.addProperty("outcome", "completed");
                record.addProperty("operation_id", "c".repeat(32));
                record.add("request_id", original.get("request_id").deepCopy());
                record.add("profile", original.get("profile").deepCopy());
                boolean start = "session.start".equals(original.get("op").getAsString());
                record.addProperty("ownership_id", start ? body.getAsJsonObject("session").get("ownership_id").getAsString()
                        : original.getAsJsonObject("session").get("ownership_id").getAsString());
                record.add("op", original.get("op").deepCopy());
                record.addProperty("scope", start ? "profile:" + profile : "session:" + original.getAsJsonObject("session").get("id").getAsString());
                if (start) record.add("owned_session_observed", body.getAsJsonObject("session").deepCopy());
                record.add("response", envelope(original, body));
                return reply(envelope(request, record));
            }
            default:
                throw new AssertionError("Unexpected Voyemu request: " + op);
        }
    }

    /** The {@code session.start} result Voyemu states for a machine manifest digest. */
    public JsonObject startedBody(String digest) {
        JsonObject result = new JsonObject();
        result.addProperty("profile", profile);
        result.addProperty("background", true);
        result.addProperty("machine", machine.getFileName().toString());
        result.addProperty("machine_seed", machine.toString());
        addDigest(result, digest);
        JsonObject owned = new JsonObject();
        owned.addProperty("id", session);
        owned.addProperty("ownership_id", ownership);
        result.add("session", owned);
        return result;
    }

    private JsonObject stopBody(String stoppedSession) {
        JsonObject cleanup = new JsonObject();
        cleanup.addProperty("verified", verifiedCleanup);
        cleanup.addProperty("supervisor_endpoint_closed", true);
        cleanup.addProperty("supervisor_lock_released", true);
        JsonObject result = new JsonObject();
        result.addProperty("session_id", stoppedSession);
        result.addProperty("accepted", true);
        result.add("cleanup", cleanup);
        return result;
    }

    private static void addDigest(JsonObject result, String digest) {
        if (digest != null) result.addProperty("machine_manifest_sha256", digest);
    }

    private static VoyemuClient.ProcessResult reply(JsonObject response) {
        return new VoyemuClient.ProcessResult(0, false, response.toString() + "\n", "");
    }
}
