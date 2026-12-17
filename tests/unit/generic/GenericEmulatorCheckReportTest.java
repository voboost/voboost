package ru.voboost.tests;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.EmulatorCheckReport.CaseCoverage;
import ru.voboost.tests.EmulatorCheckReport.Coverage;

class GenericEmulatorCheckReportTest {
    @Test void runningLaneRetainsEarlierFailureWithoutClaimingAReleaseResult() {
        var selected = List.of(
                new EmulatorCheckReport.Case("Warning.restarts", "agents", List.of("vehicle-drive-pedestrian-warning")),
                new EmulatorCheckReport.Case("Electric.starts", "agents", List.of("vehicle-drive-forced-ev")),
                new EmulatorCheckReport.Case("Electric.cycles", "agents", List.of("vehicle-drive-forced-ev")));
        var progress = EmulatorCheckReport.progress("voyemu-session", selected, Map.of(
                "Warning.restarts", new EmulatorCheckReport.Outcome("failed", "awaiting QNX\nrevision 12"),
                "Electric.starts", new EmulatorCheckReport.Outcome("running", null),
                "Installer.upgrades", new EmulatorCheckReport.Outcome("passed", null)));

        assertEquals("case-progress", progress.get("kind").getAsString());
        assertEquals("voyemu-session", progress.get("session").getAsString());
        assertFalse(progress.has("status"));
        var cases = progress.getAsJsonArray("cases");
        assertEquals(3, cases.size());
        assertEquals("failed", cases.get(0).getAsJsonObject().get("status").getAsString());
        assertEquals("awaiting QNX revision 12", cases.get(0).getAsJsonObject().get("diagnostic").getAsString());
        assertEquals("running", cases.get(1).getAsJsonObject().get("status").getAsString());
        assertEquals("not-run", cases.get(2).getAsJsonObject().get("status").getAsString());
    }

    @Test void emptySelectionsCannotPassEvenWithAForeignSuccess() {
        for (boolean full : List.of(true, false)) {
            var report = EmulatorCheckReport.summarize(List.of(),
                    Map.of("other", new EmulatorCheckReport.Outcome("passed", null)), List.of(), full, null);
            assertEquals("incomplete", report.get("status").getAsString());
        }
    }

    @Test void missingAndSkippedCoverageCannotPassAFullCheck() {
        var report = EmulatorCheckReport.summarize(List.of(
                new EmulatorCheckReport.Case("Launcher.movesIcon", "agents", List.of("launcher")),
                new EmulatorCheckReport.Case("ForcedEv.keepsSelection", "agents", List.of("forced-ev"))),
                Map.of("Launcher.movesIcon", new EmulatorCheckReport.Outcome("passed", null), "ForcedEv.keepsSelection", new EmulatorCheckReport.Outcome("skipped", null)),
                List.of("launcher", "forced-ev", "phone"), true, null);
        assertEquals("incomplete", report.get("status").getAsString());
        var agents = report.getAsJsonObject("agents");
        assertEquals("passed", agents.get("launcher").getAsString());
        assertEquals("skipped", agents.get("forced-ev").getAsString());
        assertEquals("uncovered", agents.get("phone").getAsString());
    }

    @Test void onePassingCaseCannotCoverAnotherRequiredFunctionOfTheSameAgent() {
        var selected = List.of(new EmulatorCheckReport.Case(
                "Launcher.movesIcon", "agents", List.of("launcher")));
        var required = List.of(
                new EmulatorCheckReport.Function("launcher.icon-order", "launcher",
                        List.of(new CaseCoverage("Launcher.movesIcon", Coverage.COMPLETE))),
                new EmulatorCheckReport.Function("launcher.running-window", "launcher",
                        List.of(new CaseCoverage("Launcher.resizesWindow", Coverage.COMPLETE))),
                new EmulatorCheckReport.Function("launcher.custom-layout", "launcher", List.of()));
        var outcomes = Map.of("Launcher.movesIcon", new EmulatorCheckReport.Outcome("passed", null));
        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of("launcher"), required, true, null);
        assertEquals("incomplete", report.get("status").getAsString());
        assertEquals("uncovered", report.getAsJsonObject("agents").get("launcher").getAsString());
        var functions = report.getAsJsonObject("functions");
        assertEquals("passed", functions.getAsJsonObject("launcher.icon-order").get("status").getAsString());
        assertEquals("uncovered", functions.getAsJsonObject("launcher.running-window").get("status").getAsString());
        assertEquals("uncovered", functions.getAsJsonObject("launcher.custom-layout").get("status").getAsString());
        assertEquals("Launcher.resizesWindow", functions.getAsJsonObject("launcher.running-window")
                .getAsJsonArray("cases").get(0).getAsString());
    }

    @Test void aFailingCaseCountsEvenWhenTheAgentsRequiredFunctionsPass() {
        String agent = "font-cyrillic";
        String navi = "AgentFontCyrillic.changesTheNaviMoscowRasterOnlyWhenEnabled";
        String callerName = "AgentFontCyrillic.rendersCompactCyrillicCallerNameInAndroidAndQnx";
        String editor = "AgentKeyboard.commitsCyrillicThroughTheOriginalEditor";
        var selected = List.of(
                new EmulatorCheckReport.Case(navi, "agents", List.of(agent), true),
                new EmulatorCheckReport.Case(callerName, "agents", List.of(agent), true),
                new EmulatorCheckReport.Case(editor, "agents", List.of(agent), true));
        var required = List.of(
                new EmulatorCheckReport.Function("font-cyrillic.navi-visible-cyrillic", agent,
                        List.of(new CaseCoverage(navi, Coverage.COMPLETE))),
                new EmulatorCheckReport.Function("font-cyrillic.phone-and-cluster-cyrillic", agent,
                        List.of(new CaseCoverage(callerName, Coverage.COMPLETE))));
        var passed = new EmulatorCheckReport.Outcome("passed", null);
        var outcomes = Map.of(navi, passed, callerName, passed,
                editor, new EmulatorCheckReport.Outcome("failed", "Cyrillic input was not committed"));

        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of(agent), required, true, null);

        assertEquals("failed", report.getAsJsonObject("agents").get(agent).getAsString());
    }

    @Test void severalMappedCasesAreRequiredAndAFunctionCanStillHavePartialProof() {
        var selected = List.of(
                new EmulatorCheckReport.Case("Installer.installs", "installer", List.of()),
                new EmulatorCheckReport.Case("Installer.reboots", "installer", List.of()),
                new EmulatorCheckReport.Case("Phone.imports", "agents", List.of("phone")));
        var required = List.of(
                new EmulatorCheckReport.Function("installer.reinstall", null, List.of(
                        new CaseCoverage("Installer.installs", Coverage.COMPLETE),
                        new CaseCoverage("Installer.reboots", Coverage.COMPLETE))),
                new EmulatorCheckReport.Function("phone.calls", "phone",
                        List.of(new CaseCoverage("Phone.imports", Coverage.PARTIAL))));
        var outcomes = Map.of("Installer.installs", new EmulatorCheckReport.Outcome("passed", null), "Installer.reboots", new EmulatorCheckReport.Outcome("blocked", null), "Phone.imports", new EmulatorCheckReport.Outcome("passed", null));
        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of("phone"), required, true, null);
        assertEquals("incomplete", report.get("status").getAsString());
        var functions = report.getAsJsonObject("functions");
        assertEquals("blocked", functions.getAsJsonObject("installer.reinstall").get("status").getAsString());
        assertEquals("partial", functions.getAsJsonObject("phone.calls").get("status").getAsString());
        assertEquals("partial", report.getAsJsonObject("agents").get("phone").getAsString());
    }

    @Test void aCaseWithPartialAgentCoverageCanFullyCoverANarrowFunction() {
        var selected = List.of(new EmulatorCheckReport.Case(
                "MediaApps.filtersAndRestoresOemLauncherSources", "agents", List.of("media-apps"), true));
        var required = List.of(new EmulatorCheckReport.Function("media-apps.filter-and-restore-launcher-sources",
                "media-apps", List.of(new CaseCoverage("MediaApps.filtersAndRestoresOemLauncherSources",
                        Coverage.COMPLETE))));
        var outcomes = Map.of("MediaApps.filtersAndRestoresOemLauncherSources",
                new EmulatorCheckReport.Outcome("passed", null));

        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of("media-apps"), required, true, null);

        assertEquals("passed", report.getAsJsonObject("functions")
                .getAsJsonObject("media-apps.filter-and-restore-launcher-sources").get("status").getAsString());
        assertEquals("passed", report.getAsJsonObject("agents").get("media-apps").getAsString());
        assertEquals("passed", report.get("status").getAsString());
        assertTrue(report.getAsJsonArray("cases").get(0).getAsJsonObject().get("partialCoverage").getAsBoolean());
    }

    @Test void preparationFailureKeepsCasesNotRunAndFailsTheRun() {
        JsonObject report = EmulatorCheckReport.summarize(List.of(
                new EmulatorCheckReport.Case("Installer.installs", "installer", List.of())),
                Map.of(), List.of(), false, "emulator preparation failed");
        assertEquals("failed", report.get("status").getAsString());
        assertEquals("not-run", report.getAsJsonArray("cases").get(0).getAsJsonObject()
                .get("status").getAsString());
    }

    @Test void failureAndFixtureBlockKeepTheirIndividualDiagnosticsInOneReport() {
        var selected = List.of(
                new EmulatorCheckReport.Case("Installer.reapplies", "installer", List.of()),
                new EmulatorCheckReport.Case("Phone.calls", "agents", List.of("phone")),
                new EmulatorCheckReport.Case("Launcher.moves", "agents", List.of("launcher")));
        var outcomes = Map.of(
                "Installer.reapplies", new EmulatorCheckReport.Outcome("failed", "Settings unavailable\nUI tree rejected"),
                "Phone.calls", new EmulatorCheckReport.Outcome("blocked", "Gauge observation unavailable"));
        var required = List.of(new EmulatorCheckReport.Function("installer.reapply", null,
                List.of(new CaseCoverage("Installer.reapplies", Coverage.COMPLETE))));
        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of("phone", "launcher"),
                required, true, null);
        var cases = report.getAsJsonArray("cases");
        assertEquals("Settings unavailable UI tree rejected", cases.get(0).getAsJsonObject().get("diagnostic").getAsString());
        assertEquals("Gauge observation unavailable", cases.get(1).getAsJsonObject().get("diagnostic").getAsString());
        assertEquals("not-run", cases.get(2).getAsJsonObject().get("status").getAsString());
        assertFalse(cases.get(2).getAsJsonObject().has("diagnostic"));
        assertEquals("failed", report.getAsJsonObject("functions").getAsJsonObject("installer.reapply")
                .get("status").getAsString());
        assertEquals("failed", report.get("status").getAsString());
    }

    @Test void aFocusedRunMayPassAndStillReportsUncoveredAgents() {
        var report = EmulatorCheckReport.summarize(List.of(
                new EmulatorCheckReport.Case("Launcher.movesIcon", "agents", List.of("launcher"))),
                Map.of("Launcher.movesIcon", new EmulatorCheckReport.Outcome("passed", null)), List.of("launcher", "phone"), false, null);
        assertEquals("passed", report.get("status").getAsString());
        assertEquals("uncovered", report.getAsJsonObject("agents").get("phone").getAsString());
    }

    @Test void aPassingPartialCaseDoesNotCompleteAnAgentsCoverage() {
        var report = EmulatorCheckReport.summarize(List.of(
                new EmulatorCheckReport.Case("AutoLift.readsRow", "agents", List.of("auto-lift"), true)),
                Map.of("AutoLift.readsRow", new EmulatorCheckReport.Outcome("passed", null)), List.of("auto-lift"), true, null);
        assertEquals("partial", report.getAsJsonObject("agents").get("auto-lift").getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void anUnmetFixturePrerequisiteRemainsBlockedInAgentCoverage() {
        var report = EmulatorCheckReport.summarize(List.of(
                new EmulatorCheckReport.Case("Launcher.movesIcon", "agents", List.of("launcher"))),
                Map.of("Launcher.movesIcon", new EmulatorCheckReport.Outcome("blocked", null)), List.of("launcher"), true, null);
        assertEquals("blocked", report.getAsJsonObject("agents").get("launcher").getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void aPlaceholderScenarioKeepsItsFunctionAnOpenGapEvenWhenItPasses() {
        String agent = "vehicle-display-auto-lift";
        String stub = "AgentVehicleDisplayAutoLift.restoresTheSettingAfterColdBoot";
        String reason = "The A9 CAN fixture's PEPS persistence allowlist omits SCREEN_AUTO_LIFT_CTRL.";
        var selected = List.of(new EmulatorCheckReport.Case(stub, "agents", List.of(agent)));
        var required = List.of(new EmulatorCheckReport.Function("agent-vehicle-display-auto-lift.cold-persistence", agent,
                List.of(new CaseCoverage(stub, Coverage.PLACEHOLDER, reason))));

        var report = EmulatorCheckReport.summarize(selected,
                Map.of(stub, new EmulatorCheckReport.Outcome("passed", null)), List.of(agent), required, true, null);

        var function = report.getAsJsonObject("functions")
                .getAsJsonObject("agent-vehicle-display-auto-lift.cold-persistence");
        assertEquals("uncovered", function.get("status").getAsString());
        assertEquals(reason, function.get("diagnostic").getAsString());
        assertEquals(stub, function.getAsJsonArray("cases").get(0).getAsString());
        assertEquals("uncovered", report.getAsJsonObject("agents").get(agent).getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void aBlockedPlaceholderReportsTheGapInsteadOfAnEnvironmentBlock() {
        String agent = "phone";
        String real = "AgentPhone.preservesTheImportedPlusOnlyWhenEnabled";
        String stub = "AgentPhone.importsStructuredVcardNamesThroughTheOemProducer";
        String reason = "The synthetic PBAP adapter needs to deliver a structured vCard through the OEM parser.";
        var selected = List.of(
                new EmulatorCheckReport.Case(real, "agents", List.of(agent), true),
                new EmulatorCheckReport.Case(stub, "agents", List.of(agent), true));
        var required = List.of(new EmulatorCheckReport.Function("agent-phone.structured-vcard-import", agent,
                List.of(new CaseCoverage(stub, Coverage.PLACEHOLDER, reason))));
        var outcomes = Map.of(real, new EmulatorCheckReport.Outcome("passed", null),
                stub, new EmulatorCheckReport.Outcome("blocked", "preformatted name fixture"));

        var report = EmulatorCheckReport.summarize(selected, outcomes, List.of(agent), required, true, null);

        var placeholder = report.getAsJsonArray("cases").get(1).getAsJsonObject();
        assertEquals("blocked", placeholder.get("status").getAsString());
        assertEquals("preformatted name fixture", placeholder.get("diagnostic").getAsString());
        var function = report.getAsJsonObject("functions").getAsJsonObject("agent-phone.structured-vcard-import");
        assertEquals("uncovered", function.get("status").getAsString());
        assertEquals(reason, function.get("diagnostic").getAsString());
        assertEquals("uncovered", report.getAsJsonObject("agents").get(agent).getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void aPlaceholderStaysAnOpenGapWhenItsLaneNeverRuns() {
        String stub = "ru.voboost.tests.installer.cli.InstallerCliLifecycleTest.rollsBackFailedMixedUpdate";
        String reason = "Mixed APK/native packages and a bounded activation failure are required.";
        var selected = List.of(new EmulatorCheckReport.Case(stub, "installer", List.of()));
        var required = List.of(new EmulatorCheckReport.Function("installer-cli.rollback-mixed-update", null,
                List.of(new CaseCoverage(stub, Coverage.PLACEHOLDER, reason))));

        var report = EmulatorCheckReport.summarize(selected, Map.of(), List.of(), required, true, null);

        assertEquals("not-run", report.getAsJsonArray("cases").get(0).getAsJsonObject().get("status").getAsString());
        var function = report.getAsJsonObject("functions").getAsJsonObject("installer-cli.rollback-mixed-update");
        assertEquals("uncovered", function.get("status").getAsString());
        assertEquals(reason, function.get("diagnostic").getAsString());
        assertEquals("incomplete", report.get("status").getAsString());
    }

    @Test void onlyAPlaceholderProofNamesWhatItsScenarioMisses() {
        assertThrows(IllegalArgumentException.class,
                () -> new CaseCoverage("Launcher.movesIcon", Coverage.PLACEHOLDER, null));
        assertThrows(IllegalArgumentException.class,
                () -> new CaseCoverage("Launcher.movesIcon", Coverage.PLACEHOLDER, " "));
        assertThrows(IllegalArgumentException.class,
                () -> new CaseCoverage("Launcher.movesIcon", Coverage.COMPLETE, "nothing is missing"));
        assertEquals("no wheel route", new CaseCoverage("Launcher.movesIcon", Coverage.PLACEHOLDER, "no wheel route").reason());
        assertNull(new EmulatorCheckReport.Function("launcher.icon-order", "launcher",
                List.of(new CaseCoverage("Launcher.movesIcon", Coverage.COMPLETE))).gap());
    }
}
