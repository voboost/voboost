package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.EmulatorCheckReport;
import ru.voboost.tests.EmulatorCheckReport.CaseCoverage;
import ru.voboost.tests.EmulatorCheckReport.Coverage;
import ru.voboost.tests.EmulatorCheckReport.Function;

class EmulatorCoverageTest {
    /** Required behaviors whose scenario only records what it still needs. */
    private static final List<String> PLACEHOLDER_FUNCTIONS = List.of(
            "agent-media-apps.activate-and-remove-source-in-launcher-and-media",
            "agent-media-popup-external-apps.island-track-artwork-timeout-and-priority",
            "agent-phone.oem-date-fallback",
            "agent-phone.structured-vcard-import",
            "agent-steering-media-app-switcher.cycle-media-application-and-oem-passthrough",
            "agent-steering-media-session.transport-controls-and-call-passthrough",
            "agent-vehicle-display-auto-lift.cold-persistence",
            "agent-vehicle-display-auto-lift.panel-movement",
            "agent-vehicle-display-auto-lift.unconfirmed-write",
            "agent-vehicle-restore-drive.save-guest-mode-and-send-first-cold-start-packet",
            "agent-vehicle-restore-seats.save-and-restore-seats-and-mirrors",
            "installer-cli.rollback-mixed-update",
            "installer-gui.controls-and-appearance",
            "installer-gui.export-logs-and-cancel-folder-picker",
            "installer-gui.no-device-unauthorized-and-unsupported",
            "installer-gui.reinstall-degraded-product");

    @Test void placeholderScenariosRemainOpenGapsWhenEveryDiscoveredCasePasses() throws Exception {
        var discovered = EmulatorRun.select("all", null);
        var agents = agents(discovered);
        var functions = EmulatorCoverage.required(agents);
        assertDoesNotThrow(() -> EmulatorCoverage.validateKnownCases(discovered.caseNames(), functions));
        assertEquals(PLACEHOLDER_FUNCTIONS, functions.stream().filter(function -> function.gap() != null)
                .map(Function::id).sorted().toList());

        var outcomes = new HashMap<String, EmulatorCheckReport.Outcome>();
        discovered.caseNames().forEach(id -> outcomes.put(id, new EmulatorCheckReport.Outcome("passed", null)));
        var report = EmulatorCheckReport.summarize(discovered.reportCases(), outcomes, agents, functions, true, null);

        var reported = report.getAsJsonObject("functions");
        for (var function : functions) {
            if (function.gap() == null) continue;
            assertEquals("uncovered", reported.getAsJsonObject(function.id()).get("status").getAsString(), function.id());
            assertEquals(function.gap(), reported.getAsJsonObject(function.id()).get("diagnostic").getAsString(), function.id());
        }
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void aCaseThatCannotReachTheEmulatorFixtureIsNeverARealProof() throws Exception {
        var discovered = EmulatorRun.select("all", null);
        var placeholders = EmulatorCoverage.required(agents(discovered)).stream()
                .flatMap(function -> function.proofs().stream())
                .filter(proof -> proof.coverage() == Coverage.PLACEHOLDER).map(CaseCoverage::id)
                .collect(Collectors.toSet());
        // The fixture reaches a case only as a parameter; without one a case has nothing to verify.
        var parameterless = new java.util.HashSet<String>();
        for (String name : discovered.caseNames()) {
            int separator = name.lastIndexOf('.');
            for (var method : Class.forName(name.substring(0, separator)).getDeclaredMethods())
                if (method.getName().equals(name.substring(separator + 1)) && method.getParameterCount() == 0)
                    parameterless.add(name);
        }
        assertFalse(parameterless.isEmpty());
        for (String name : parameterless)
            assertTrue(placeholders.contains(name), name + " is registered as a real proof");
    }

    private static List<String> agents(EmulatorRun.Plan plan) {
        return plan.reportCases().stream().flatMap(test -> test.agents().stream()).distinct().toList();
    }
}
