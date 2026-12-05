package ru.voboost.tests.agents;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

/** Collects live prerequisites without sending a wheel event or changing guest state. */
final class MediaCasePreflight {
    private MediaCasePreflight() {}

    static void blockForMissingFixture(EmulatorPreparation prepared, String agent, String missing)
            throws Exception {
        var api = prepared.session.apiInfo();
        Set<String> operations = operations(api);
        var evidence = new JsonObject();
        evidence.add("api", api);
        String scope = !operations.contains("multimedia.launch") || !operations.contains("session.ui")
                ? "Voyemu cannot launch fixtures or observe their UI. " : "";
        blocked(prepared, agent, evidence, scope + missing);
    }

    static void blockForMissingWheel(EmulatorPreparation prepared, String agent, Map<String, Integer> buttons,
            String missing) throws Exception {
        var api = prepared.session.apiInfo();
        var status = prepared.session.liveStatus();
        var evidence = new JsonObject();
        evidence.add("api", api);
        evidence.add("wheelCapability", status.get("wheel_capability"));
        var routes = new JsonObject();
        JsonElement available = status.get("wheel_routes");
        if (available != null && available.isJsonObject()) {
            for (String button : buttons.keySet()) routes.add(button, available.getAsJsonObject().get(button));
        }
        evidence.add("wheelRoutes", routes);
        Set<String> operations = operations(api);
        String routeReason;
        if (!operations.containsAll(Set.of("input.wheel.press", "input.wheel.release"))
                || !buttons.entrySet().stream().allMatch(button -> mapped(routes, button.getKey(), button.getValue()))) {
            routeReason = "Voyemu lacks a live wheel mapping and owned press/release for the required buttons.";
        } else {
            routeReason = "Voyemu exposes a wheel code mapping; the receipt lacks proof of entry into the stock "
                    + "com.qinggan.keymanager.service TranslatorSink.translate(KeyEvent). On A9 the current "
                    + "WheelControl dispatches via KeyManagerStub.";
        }
        blocked(prepared, agent, evidence, routeReason + " " + missing);
    }

    private static boolean mapped(JsonObject routes, String button, int targetCode) {
        JsonElement route = routes.get(button);
        if (route == null || !route.isJsonObject()) return false;
        JsonElement android = route.getAsJsonObject().get("android");
        if (android == null || !android.isJsonObject()) return false;
        JsonElement code = android.getAsJsonObject().get("key_code");
        return code != null && code.isJsonPrimitive() && code.getAsJsonPrimitive().isNumber()
                && Integer.toString(targetCode).equals(code.getAsString());
    }

    private static Set<String> operations(JsonObject discovery) throws IOException {
        if (!"voyemu.test".equals(EmulatorPreparation.field(discovery, "api"))
                || !(discovery.get("operations") instanceof JsonArray rows)) {
            throw new IOException("Voyemu discovery does not contain its operation inventory");
        }
        var names = new HashSet<String>();
        for (JsonElement row : rows) {
            if (!row.isJsonPrimitive() || !row.getAsJsonPrimitive().isString() || row.getAsString().isBlank()
                    || !names.add(row.getAsString())) throw new IOException("Invalid Voyemu operation inventory");
        }
        return names;
    }

    private static void blocked(EmulatorPreparation prepared, String agent, JsonObject evidence, String reason)
            throws IOException {
        evidence.addProperty("agent", agent);
        evidence.addProperty("sessionId", prepared.session.session().id());
        evidence.addProperty("status", "blocked");
        evidence.addProperty("reason", reason);
        Path directory = RunFiles.directory(prepared.work.resolve("media-prerequisites"));
        Path file = directory.resolve(agent + "-" + UUID.randomUUID() + ".json");
        RunFiles.write(file, evidence);
        throw EmulatorFixture.blocked(reason + " Evidence: " + file);
    }
}
