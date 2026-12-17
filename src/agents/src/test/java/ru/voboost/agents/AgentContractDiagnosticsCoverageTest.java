package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import ru.voboost.agents.AgentContractDefinition.MatchKind;
import ru.voboost.agents.AgentContractDefinition.MatchNode;

class AgentContractDiagnosticsCoverageTest {
    @Test
    void shortCircuitReportsSkippedCapabilityWithoutProbingIt() throws Exception {
        checkSelection(MatchKind.ALL_OF, false, "allOf-prior-mismatch");
        checkSelection(MatchKind.ANY_OF, true, "anyOf-prior-match");
    }

    private static MatchNode capability(String name) {
        return new MatchNode(
                MatchKind.CLASS, new MatchNode[0], null, name, null, null, null, null, null);
    }

    private static void checkSelection(MatchKind kind, boolean present, String cause)
            throws Exception {
        List<String> calls = new ArrayList<>();
        AgentContractRuntimeProbe probe =
                (AgentContractRuntimeProbe)
                        Proxy.newProxyInstance(
                                AgentContractRuntimeProbe.class.getClassLoader(),
                                new Class<?>[] {AgentContractRuntimeProbe.class},
                                (proxy, method, args) -> {
                                    calls.add(method.getName() + ":" + args[0]);
                                    return present;
                                });
        MatchNode match =
                new MatchNode(
                        kind,
                        new MatchNode[] {capability("First"), capability("Skipped")},
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null);
        AgentContractDefinition definition =
                new AgentContractDefinition(
                        "fixture",
                        "case",
                        match,
                        new AgentContractDefinition.SemanticDefinition[0],
                        new AgentContractDefinition.ReadDefinition[0],
                        new AgentContractDefinition.ActionDefinition[0],
                        new AgentContractDefinition.VerificationDefinition[0]);
        AgentContractCatalog catalog =
                new AgentContractCatalog(
                        1, "fixture", "origin", Collections.singletonList(definition));
        List<String> events = new ArrayList<>();
        AgentLog.setSinkForTest((time, level, owner, message) -> events.add(message));
        try {
            assertEquals(
                    present,
                    new AgentContractSelector().select("fixture", probe, catalog).isSelected());
        } finally {
            AgentLog.setSinkForTest(null);
        }
        assertEquals(Collections.singletonList("hasClass:First"), calls);
        List<String> skipped = new ArrayList<>();
        List<String> completed = new ArrayList<>();
        for (String message : events) {
            if (!message.startsWith(AgentDiagnostics.PREFIX)) continue;
            JSONObject event = new JSONObject(message.substring(AgentDiagnostics.PREFIX.length()));
            if ("contract.selection.predicate".equals(event.getString("event"))
                    && "SKIPPED".equals(event.getString("outcome"))) {
                skipped.add(event.getJSONObject("fields").getString("cause"));
            }
            if ("contract.selection.finish".equals(event.getString("event")))
                completed.add(event.getString("outcome"));
        }
        assertEquals(Collections.singletonList(cause), skipped);
        assertEquals(Collections.singletonList(present ? "SELECTED" : "UNSUPPORTED"), completed);
    }
}
