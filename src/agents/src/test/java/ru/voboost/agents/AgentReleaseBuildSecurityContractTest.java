package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

final class AgentReleaseBuildSecurityContractTest {
    @Test
    void signingSecretIsExecutionOnlyAndReleaseBuildVerifiesTheBundle() throws Exception {
        JSONObject report =
                new JSONObject(
                        Files.readString(Paths.get(System.getProperty("agents.routeReport"))));
        JSONObject graph = report.getJSONObject("graph");
        assertTrue(graph.getJSONArray("buildRelease").toList().contains("bundleAgents"));
        assertTrue(
                graph.getJSONArray("bundleAgents")
                        .toList()
                        .containsAll(
                                Arrays.asList(
                                        "stageAgentsBundle", "verifyAgentBundleManifestContract")));
        assertTrue(
                graph.getJSONArray("stageAgentsBundle")
                        .toList()
                        .containsAll(
                                Arrays.asList(
                                        "signAgents",
                                        "generateManifest",
                                        "verifyProductionDexOwnership")));
        List<Object> routes = report.getJSONArray("routes").toList();
        assertEquals(
                Arrays.asList(
                        Arrays.asList("read", "local"),
                        Arrays.asList("read", "local"),
                        Arrays.asList("read", "decode:marker", "protected"),
                        Arrays.asList("read", "decode:invalid"),
                        Arrays.asList("read", "decode:failure", "protected")),
                routes);
    }
}
