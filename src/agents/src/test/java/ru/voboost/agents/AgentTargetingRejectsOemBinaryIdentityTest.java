package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class AgentTargetingRejectsOemBinaryIdentityTest {
    private static final List<String> FORBIDDEN =
            Arrays.asList(
                    "agenttargetidentities",
                    "baseapkpaths",
                    "signercertificate",
                    "apksha256",
                    "apkpath",
                    "filestamp",
                    "certificatesha256",
                    "expectpackage",
                    "expectedpackage",
                    "targetpackage",
                    "versionname",
                    "versioncode");

    @Test
    void runtimeApplicabilityUsesContractsInsteadOfApkIdentity() {
        AgentContractSelector selector = new AgentContractSelector();
        AgentContractCatalog catalog = AgentContractPolicyFixtures.catalog();
        AgentContractSelectorTest.FakeProbe probe = AgentContractSelectorTest.supported("free");
        assertTrue(selector.select(catalog.feature(), probe, catalog).isSelected());
        probe.forceModeConstant = false;
        int resolutions = probe.bindingResolutions;
        AgentContractSelection missing = selector.select(catalog.feature(), probe, catalog);
        org.junit.jupiter.api.Assertions.assertEquals(
                AgentContractSelection.Status.UNSUPPORTED, missing.status());
        org.junit.jupiter.api.Assertions.assertEquals(resolutions, probe.bindingResolutions);
        probe.forceModeConstant = true;
        assertTrue(selector.select(catalog.feature(), probe, catalog).isSelected());
    }

    @Test
    void targetingInputsCannotSelectByBinaryIdentity() throws Exception {
        int count = 0;
        try (Stream<Path> paths = Files.walk(Paths.get("src/main/java/ru/voboost/agents"))) {
            for (Path path : (Iterable<Path>) paths::iterator) {
                String name = path.getFileName().toString();
                if (!name.endsWith("Agent.json") && !name.endsWith("Contracts.json")) continue;
                JSONObject document = new JSONObject(Files.readString(path));
                if (name.endsWith("Agent.json")) assertFalse(document.has("package"), name);
                checkSelectors(document, name);
                count++;
            }
        }
        assertTrue(count > 0);
    }

    private static void checkSelectors(Object value, String input) throws Exception {
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            for (String key : object.keySet()) {
                String canonical =
                        key.replace("_", "").replace("-", "").toLowerCase(java.util.Locale.ROOT);
                assertFalse(FORBIDDEN.contains(canonical), input + ": " + key);
                checkSelectors(object.get(key), input);
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) checkSelectors(array.get(i), input);
        } else if (value instanceof String) {
            String scalar = (String) value;
            assertFalse(scalar.startsWith("/system/") || scalar.startsWith("/vendor/"), input);
            assertFalse(scalar.matches("[0-9a-fA-F]{64}"), input);
        }
    }
}
