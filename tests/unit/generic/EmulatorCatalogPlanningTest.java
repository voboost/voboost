package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.EmulatorCheckReport;

class EmulatorCatalogPlanningTest {
    private static final String DRIVE_CASE =
            "ru.voboost.tests.agents.AgentVehicleRestoreDrive.restoresTheFirstGuestDrivePacketAfterColdStart";
    private static final String SEATS_CASE =
            "ru.voboost.tests.agents.AgentVehicleRestoreSeats.savesAndRestoresGuestSeatAndMirrorPosition";
    private static final String QINGGAN_CASE =
            "ru.voboost.tests.agents.AgentUiQinggan.cancelsOemUninstallDialogWithoutChangingProductState";
    private static final String INSTALLER_CASE =
            "ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.reappliesCurrentPackageAndPreservesSettings";

    @TempDir Path directory;

    @Test void catalogFixtureMirrorsTheAgentReleaseProfile() throws IOException {
        // catalog() is a hand-written roster: a profile change otherwise surfaces only as an opaque
        // case diff, and only for agents that own cases. The sibling checkout is resolved from the
        // Gradle test working directory.
        var profile = JsonParser.parseString(Files.readString(Path.of("../voboost-agents/release-profile.json")))
                .getAsJsonObject();
        var stable = profileIds(profile, "stableAgents");
        var candidates = profileIds(profile, "developmentCandidates");
        assertEquals(stable, agentIds(catalog(false), "stable"), "release catalog stable agents");
        assertEquals(List.of(), agentIds(catalog(false), "unstable"), "release catalog development candidates");
        assertEquals(stable, agentIds(catalog(true), "stable"), "development catalog stable agents");
        assertEquals(candidates, agentIds(catalog(true), "unstable"), "development catalog development candidates");
    }

    @Test void releaseSelectsThePackagedExecutorAndLeavesMissingStableCoverageVisible() throws Exception {
        var agents = packagedAgents(false);
        var plan = EmulatorRun.select("all", null).forCandidate(agents);
        var cases = plan.caseNames();
        assertTrue(cases.contains(INSTALLER_CASE));
        assertTrue(cases.contains(QINGGAN_CASE));
        assertFalse(cases.stream().anyMatch(name -> name.contains("AgentVehicleRestore")));

        var functions = EmulatorCoverage.required(agents);
        assertFalse(functions.stream().anyMatch(function -> function.id().startsWith("agent-vehicle-restore-")));
        var outcomes = new HashMap<String, EmulatorCheckReport.Outcome>();
        cases.forEach(id -> outcomes.put(id, new EmulatorCheckReport.Outcome("passed", null)));
        var report = EmulatorCheckReport.summarize(plan.reportCases(), outcomes, agents, functions, true, null);
        assertEquals("uncovered", report.getAsJsonObject("agents").get("login-activation-skip").getAsString());
        assertEquals("uncovered", report.getAsJsonObject("functions")
                .getAsJsonObject("agent-ui-qinggan.oem-control-geometry-themes-and-interaction")
                .get("status").getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void aCandidateWithoutThePedestrianWarningClusterModuleKeepsItsIconCasesAnOpenGap() throws Exception {
        // The agent is packaged, so its cases stay planned; only the five OFF-indicator cases need its light module.
        var agents = packagedAgents(false);
        var plan = EmulatorRun.select("all", null).forCandidate(agents);
        var iconCases = plan.caseNames().stream()
                .filter(name -> name.contains(".AgentPedestrianWarning.")
                        && !name.endsWith(".keepsSoundDisabledAfterColdRestart"))
                .toList();
        assertEquals(List.of(
                "ru.voboost.tests.agents.AgentPedestrianWarning.hidesAndRestoresOffIconAfterColdRestart",
                "ru.voboost.tests.agents.AgentPedestrianWarning.hidesOffIconFromDrawer",
                "ru.voboost.tests.agents.AgentPedestrianWarning.hidesOffIconFromVehicleSettings",
                "ru.voboost.tests.agents.AgentPedestrianWarning.keepsOffIconHiddenAfterColdRestart",
                "ru.voboost.tests.agents.AgentPedestrianWarning.keepsSoundDisabledAndIconsUnchangedAfterMultimediaRestart"),
                iconCases);

        var functions = EmulatorCoverage.required(agents);
        var outcomes = new HashMap<String, EmulatorCheckReport.Outcome>();
        plan.caseNames().forEach(id -> outcomes.put(id, new EmulatorCheckReport.Outcome("passed", null)));
        // A blocked capability is neither a passed proof nor a product failure, whatever the other cases do.
        iconCases.forEach(id -> outcomes.put(id, new EmulatorCheckReport.Outcome("blocked",
                "The candidate has no QNX (cluster) target for vehicle-drive-pedestrian-warning")));
        var report = EmulatorCheckReport.summarize(plan.reportCases(), outcomes, agents, functions, true, null);
        assertEquals("incomplete", report.get("status").getAsString());
        assertEquals("blocked", report.getAsJsonObject("agents").get("vehicle-drive-pedestrian-warning").getAsString());
        var reported = report.getAsJsonObject("functions");
        for (String id : List.of("agent-vehicle-drive-pedestrian-warning.vehicle-settings",
                "agent-vehicle-drive-pedestrian-warning.drawer", "agent-vehicle-drive-pedestrian-warning.cold-boot-icons",
                // The passing sound case of the same function does not cover its icon case.
                "agent-vehicle-drive-pedestrian-warning.sound-and-icons-across-restarts"))
            assertEquals("blocked", reported.getAsJsonObject(id).get("status").getAsString(), id);
    }

    @Test void developmentSelectsAllDiscoveredCasesIncludingUnstableAgents() throws Exception {
        var agents = packagedAgents(true);
        var discovered = EmulatorRun.select("all", null);
        var selected = discovered.forCandidate(agents);
        assertEquals(discovered.caseNames(), selected.caseNames());
        assertTrue(selected.caseNames().containsAll(List.of(DRIVE_CASE, SEATS_CASE, QINGGAN_CASE)));
    }

    @Test void defaultPlanOmitsNativeGuiAndSchedulesTheStartupRejectionLast() throws Exception {
        var full = EmulatorRun.select("all", null).forCandidate(packagedAgents(true));
        var installer = EmulatorRun.select("installer-cli", null).caseNames();
        var agents = EmulatorRun.select("agents", null).caseNames();
        var lifecycle = EmulatorRun.select("generic", null).caseNames();
        var cases = full.caseNames();
        assertEquals(86, cases.size()); // 87 at baseline, minus 7 GUI methods, plus 6 new CLI methods.
        assertEquals(cases.size(), cases.stream().distinct().count());
        assertEquals(22, installer.size());
        assertEquals(63, agents.size());
        assertEquals(1, lifecycle.size());
        assertEquals(java.util.stream.Stream.of(lifecycle, installer, agents).flatMap(List::stream).toList(), cases);
        var gui = EmulatorRun.select("installer-gui", null).caseNames();
        assertEquals(7, gui.size());
        assertTrue(java.util.Collections.disjoint(cases, gui));
        assertEquals("ru.voboost.tests.agents.AgentSettingsSections.keepsTheSavedStartupModeWhenTheDeviceRejectsTheChange",
                cases.get(cases.size() - 1));
        for (var method : List.of("selectsExactDeviceInstallsReopensAndMaintains",
                "exportsLogsOnlyWithAnExplicitDestination", "retriesReadOnlyStatusAfterAdbLossOnStock",
                "installsAcrossAdbTransportLoss", "streamsLiveInstallProgressSeparatelyFromTheReceipt",
                "distinguishesEmptyUnauthorizedAndIncompatibleAdbTargets",
                "reinstallsSignedProductAfterBoundedInjectionFailure")) {
            assertEquals(1, installer.stream().filter(name -> name.endsWith("." + method)).count(), method);
        }
        var functions = EmulatorCoverage.required(packagedAgents(true));
        EmulatorCoverage.validateKnownCases(cases, functions);
        var replacements = java.util.Map.of(
                "no-device-unauthorized-and-unsupported", "distinguishesEmptyUnauthorizedAndIncompatibleAdbTargets",
                "reinstall-degraded-product", "reinstallsSignedProductAfterBoundedInjectionFailure");
        for (var replacement : replacements.entrySet()) {
            var function = functions.stream().filter(f -> f.id().equals("installer-cli." + replacement.getKey()))
                    .findFirst().orElseThrow();
            assertEquals(1, function.cases().size());
            assertTrue(function.cases().get(0).endsWith("." + replacement.getValue()));
            assertNull(function.gap());
        }
    }

    @Test void absentAgentSuiteAndExplicitCaseRejectTheReleaseCandidate() throws Exception {
        var release = candidate(false);
        var suite = EmulatorRun.select("agent-vehicle-restore-seats", null);
        var error = assertThrows(IOException.class, () -> suite.forCandidate(release));
        assertTrue(error.getMessage().contains("vehicle-restore-seats"));

        var exact = EmulatorRun.select("all", "*AgentVehicleRestoreDrive.restoresTheFirstGuestDrivePacketAfterColdStart");
        error = assertThrows(IOException.class, () -> exact.forCandidate(release));
        assertTrue(error.getMessage().contains("vehicle-restore-drive"));
    }

    @Test void aMissingScenarioIsAnErrorOnlyWhenItsAgentIsPackaged() throws Exception {
        var discovered = EmulatorRun.select("all", null).caseNames().stream()
                .filter(name -> !DRIVE_CASE.equals(name)).toList();
        var releaseFunctions = EmulatorCoverage.required(packagedAgents(false));
        var developmentFunctions = EmulatorCoverage.required(packagedAgents(true));
        assertDoesNotThrow(() -> EmulatorCoverage.validateKnownCases(discovered, releaseFunctions));
        var error = assertThrows(IOException.class,
                () -> EmulatorCoverage.validateKnownCases(discovered, developmentFunctions));
        assertTrue(error.getMessage().contains(DRIVE_CASE));
    }

    @Test void aCaseThatExercisesTwoAgentsRequiresBothToBePackaged() throws Exception {
        var plan = EmulatorRun.select("agents", null);
        var available = plan.forCandidate(List.of("vehicle-drive-forced-ev")).caseNames();
        assertTrue(available.stream().anyMatch(name -> name.endsWith(".preservesExplicitVehicleSettingsOnAndOff")));
        assertFalse(available.stream().anyMatch(name -> name.endsWith(".restoresWithPedestrianWarningWithinFiveSeconds")));
    }

    @Test void explicitGlobRejectsEvenIfSomeMatchesCanRun() throws Exception {
        var plan = EmulatorRun.select("agents", "*AgentVehicle*");
        var release = candidate(false);
        var error = assertThrows(IOException.class, () -> plan.forCandidate(release));
        assertTrue(error.getMessage().contains(DRIVE_CASE + " [vehicle-restore-drive]"));
        assertTrue(error.getMessage().contains(SEATS_CASE + " [vehicle-restore-seats]"));
    }

    @Test void aNamedSuiteRejectsAnUnavailableCompoundCaseInsteadOfRunningASubset() throws Exception {
        var plan = EmulatorRun.select("agent-forced-ev", null);
        var error = assertThrows(IOException.class, () -> plan.forCandidate(List.of("vehicle-drive-forced-ev")));
        assertTrue(error.getMessage().contains(".restoresWithPedestrianWarningWithinFiveSeconds"));
        assertTrue(error.getMessage().contains("vehicle-drive-pedestrian-warning"));
    }

    @Test void keyboardAndSettingsCasesRequireBothConflictingKeyboardAgents() throws Exception {
        var plan = EmulatorRun.select("agents", null);
        var missingRussian = plan.forCandidate(List.of("settings", "keyboard-en", "font-cyrillic")).caseNames();
        assertFalse(missingRussian.stream().anyMatch(name -> name.contains(".AgentKeyboard.")));
        assertFalse(missingRussian.stream().anyMatch(name -> name.endsWith(".switchesBetweenConflictingKeyboardSelections")));
    }

    private List<String> packagedAgents(boolean development) throws IOException {
        return EmulatorPreparation.packagedAgents(candidate(development));
    }

    private static List<String> profileIds(JsonObject profile, String field) {
        return profile.has(field) ? profile.getAsJsonArray(field).asList().stream()
                .map(JsonElement::getAsString).sorted().toList() : List.of();
    }

    private static List<String> agentIds(JsonObject fixture, String status) {
        return fixture.getAsJsonArray("agents").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(agent -> agent.has("status") && status.equals(agent.get("status").getAsString()))
                .map(agent -> agent.get("id").getAsString()).sorted().toList();
    }

    private EmulatorPreparation.Candidate candidate(boolean development) throws IOException {
        Path app = directory.resolve(development ? "dev.app" : "release.app");
        Path resources = Files.createDirectories(app.resolve("Contents/Resources"));
        Files.writeString(resources.resolve("agents.json"), catalog(development).toString());
        return new EmulatorPreparation.Candidate(directory.resolve("candidate.dmg"), app, null,
                "manifest", "release", "catalog");
    }

    private static JsonObject catalog(boolean development) {
        // The projection of a verified schema-2 catalog read by the planner.
        // Stable IDs mirror ../voboost-agents/release-profile.json; development adds its candidates.
        // catalogFixtureMirrorsTheAgentReleaseProfile fails when that hand-written mirror drifts.
        var catalog = JsonParser.parseString("""
                {"schemaVersion":2,"agents":[
                    {"id":"settings","status":"stable"},
                    {"id":"font-cyrillic","status":"stable"},
                    {"id":"keyboard-ru","status":"stable"},
                    {"id":"keyboard-en","status":"stable"},
                    {"id":"launcher","status":"stable"},
                    {"id":"vehicle-drive-forced-ev","status":"stable"},
                    {"id":"vehicle-drive-pedestrian-warning","status":"stable"},
                    {"id":"phone","status":"stable"},
                    {"id":"media-apps","status":"stable"},
                    {"id":"media-popup-external-apps","status":"stable"},
                    {"id":"steering-media-app-switcher","status":"stable"},
                    {"id":"steering-media-session","status":"stable"},
                    {"id":"settings-engineering-menu","status":"stable"},
                    {"id":"login-activation-skip","status":"stable"},
                    {"id":"vehicle-display-auto-lift","status":"stable"},
                    {"id":"vehicle-drive-outing","status":"stable"},
                    {"id":"i18n-ru","status":"stable"},
                    {"id":"i18n-en","status":"stable"},
                    {"id":"cluster-theme-minimalist","status":"stable"},
                    {"id":"ui-qinggan","kind":"executor"}
                ]}
                """).getAsJsonObject();
        if (development) {
            var entries = catalog.getAsJsonArray("agents");
            entries.add(JsonParser.parseString("{\"id\":\"vehicle-restore-drive\",\"status\":\"unstable\"}"));
            entries.add(JsonParser.parseString("{\"id\":\"vehicle-restore-seats\",\"status\":\"unstable\"}"));
        }
        return catalog;
    }
}
