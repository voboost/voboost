package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The OFF-indicator cases need the pedestrian-warning cluster module of the candidate package. */
class PedestrianWarningClusterModuleTest {
    private static final String WARNING = "vehicle-drive-pedestrian-warning";

    @Test void androidOnlyShippingIsAMissingCapabilityThatNamesWhatTheCandidateHas() {
        var unavailable = assertThrows(InstallerDriver.PedestrianWarningClusterUnavailable.class,
                () -> InstallerDriver.requirePedestrianWarningClusterModule(catalog(false)));
        assertTrue(unavailable.getMessage().contains("no QNX (cluster) target for " + WARNING), unavailable.getMessage());
        for (String target : List.of("com.qinggan.app.vehiclesetting/android", "com.qinggan.app.launcher/android",
                "com.qinggan.canbus.service/android"))
            assertTrue(unavailable.getMessage().contains(target), unavailable.getMessage());
        assertTrue(unavailable.getMessage().contains("No agent selection was changed"), unavailable.getMessage());
    }

    @Test void clusterModulesOfOtherAgentsDoNotStandInForThePedestrianWarningOne() throws IOException {
        // The same release catalog ships font-cyrillic and cluster-theme-minimalist on QNX.
        var targets = InstallerDriver.clusterCheckboxTargets(catalog(false));
        assertEquals(List.of("gauge"), targets.get("font-cyrillic"));
        assertEquals(List.of("point"), targets.get("cluster-theme-minimalist"));
        assertFalse(targets.containsKey(WARNING));
        assertFalse(targets.containsKey("settings"));
        assertFalse(targets.containsKey("ui-qinggan"));
    }

    @Test void theLightModuleOfTheSameAgentSatisfiesTheCases() throws IOException {
        assertDoesNotThrow(() -> InstallerDriver.requirePedestrianWarningClusterModule(catalog(true)));
        assertEquals(List.of("light"), InstallerDriver.clusterCheckboxTargets(catalog(true)).get(WARNING));
    }

    @Test void anUnstableOrAbsentAgentIsNeverAccepted() {
        var unstable = catalog(true);
        unstable.getAsJsonArray("agents").asList().stream().map(JsonObject.class::cast)
                .filter(agent -> WARNING.equals(agent.get("id").getAsString()))
                .forEach(agent -> agent.addProperty("status", "unstable"));
        assertThrows(InstallerDriver.PedestrianWarningClusterUnavailable.class,
                () -> InstallerDriver.requirePedestrianWarningClusterModule(unstable));
        assertThrows(InstallerDriver.PedestrianWarningClusterUnavailable.class,
                () -> InstallerDriver.requirePedestrianWarningClusterModule(catalog(false, false)));
    }

    /** A schema-2 projection: stable checkbox agents, optionally with the pedestrian-warning light module. */
    private static JsonObject catalog(boolean clusterModule) {
        return catalog(clusterModule, true);
    }

    private static JsonObject catalog(boolean clusterModule, boolean warningAgent) {
        var catalog = JsonParser.parseString("""
                {"schemaVersion":2,"agents":[
                  {"id":"settings","status":"stable","activation":{"type":"checkbox","default":false},
                   "targets":[{"process":"com.qinggan.app.setting","platform":"android"}]},
                  {"id":"font-cyrillic","status":"stable","activation":{"type":"checkbox","default":false},
                   "targets":[{"process":"com.qinggan.app.launcher","platform":"android"},
                              {"process":"gauge","platform":"qnx","file":"libagent-font-cyrillic.so"}]},
                  {"id":"cluster-theme-minimalist","status":"stable","activation":{"type":"checkbox","default":false},
                   "targets":[{"process":"point","platform":"qnx","file":"libagent-cluster-theme-minimalist.so"}]},
                  {"id":"ui-qinggan","kind":"executor",
                   "targets":[{"process":"com.qinggan.app.setting","platform":"android"}]}
                ]}
                """).getAsJsonObject();
        if (!warningAgent) return catalog;
        var warning = JsonParser.parseString("""
                {"id":"vehicle-drive-pedestrian-warning","status":"stable","activation":{"type":"checkbox","default":false},
                 "targets":[{"process":"com.qinggan.app.vehiclesetting","platform":"android"},
                            {"process":"com.qinggan.app.launcher","platform":"android"},
                            {"process":"com.qinggan.canbus.service","platform":"android"}]}
                """).getAsJsonObject();
        if (clusterModule) warning.getAsJsonArray("targets").add(JsonParser.parseString(
                "{\"process\":\"light\",\"platform\":\"qnx\",\"file\":\"libagent-vehicle-drive-pedestrian-warning.so\"}"));
        catalog.getAsJsonArray("agents").add(warning);
        return catalog;
    }
}
