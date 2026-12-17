package ru.voboost.tests;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CandidateRouteTest {
    @TempDir Path root;
    private Path candidate;
    private Path previous;

    @BeforeEach void stubGradleBoundary() throws Exception {
        candidate = Files.createFile(root.resolve("candidate build.dmg"));
        previous = Files.createFile(root.resolve("previous build.dmg"));
        for (String file : List.of("product.pem", "cargo", "rustc")) Files.createFile(root.resolve(file));
        Files.copy(Path.of("check-candidate"), root.resolve("check-candidate"));
        Files.createDirectories(root.resolve("tests/build"));
        Files.writeString(root.resolve("tests/build/candidate-runner.classpath"),
                location(CandidateRoute.class) + File.pathSeparator + location(JsonObject.class));
        Files.createDirectories(root.resolve("release"));
        Files.writeString(root.resolve("release/beta1-functional-plan.json"), """
                {"schemaVersion":2,"cases":[{"number":1,"id":"install","required":true,"observable":"Installed"}],
                 "integrationCases":[],"guiCases":[],"agentCases":[]}
                """);
        Path gradle = root.resolve("tests/gradlew");
        Files.createDirectories(gradle.getParent());
        Files.writeString(gradle, """
                #!/usr/bin/env bash
                set -euo pipefail
                [[ "$1" == "-p" && "$2" == tests ]] && shift 2
                task=$1
                shift
                printf '%s\\n' "$task" >> calls
                printf '%s\\n' "$@" > "$task.args"
                run= work= candidate= previous= selection=all
                for arg in "$@"; do
                    case "$arg" in
                        -PcheckRunId=*) run=${arg#*=} ;;
                        -PcheckWorkDir=*) work=${arg#*=} ;;
                        -PcandidateDmg=*) candidate=${arg#*=} ;;
                        -PpreviousDmg=*) previous=${arg#*=} ;;
                        -Psuite=all) ;;
                        -Psuite=*|--tests) selection=focused ;;
                    esac
                    if [[ "$task" != emulatorCheck && "$arg" == --tests ]]; then exit 90; fi
                done
                case "$task" in
                    prepareCandidateCheck) ;;
                    unitTest|integrationTest)
                        if [[ "$task" == "$FAIL_STAGE" ]]; then exit 91; fi
                        mkdir -p "tests/build/test-results/$task"
                        echo '<testsuite tests="1" failures="0" errors="0" skipped="0"/>' > "tests/build/test-results/$task/TEST-route.xml"
                        if [[ "$task" == unitTest ]]; then
                            mkdir -p tests/build/reports/unit-components
                            for suite in unitComponents unitAgents unitApp unitInject unitInjectNative unitInstaller \\
                                    unitInstallerNode unitInstallerRust unitRelease unitProductTools; do
                                printf '{"runId":"%s","status":"PASS"}\\n' "$run" > "tests/build/reports/unit-components/$suite.json"
                            done
                        else
                            echo '{"schemaVersion":2,"agents":[]}' > "$work/candidate-agents.json"
                        fi
                        ;;
                    emulatorCheck)
                        if [[ "$MODE" == no-report ]]; then exit 0; fi
                        job="$work/lifecycle/check-10001"
                        mkdir -m 700 -p "$job" "$work/cases"
                        status=passed
                        cases='[{"id":"installs","status":"passed"},{"id":"updates","status":"passed"},{"id":"uninstalls","status":"passed"},{"id":"restores","status":"passed"},{"id":"agentBehavior","status":"passed"}]'
                        prior=''
                        if [[ -n "$previous" ]]; then prior=$(printf ',"previous":"%s"' "$previous"); fi
                        if [[ -z "$previous" && "$selection" == all ]]; then status=incomplete; fi
                        if [[ "$MODE" == failed ]]; then status=failed; fi
                        if [[ "$selection" == focused ]]; then cases='[{"id":"agentBehavior","status":"passed"}]'; fi
                        if [[ "$MODE" == stale-report ]]; then
                            cp previous-run-report.json "$job/report.json"
                        else
                            printf '{"schemaVersion":1,"runId":"%s","candidate":"%s"%s,"selection":"%s","status":"%s","cases":%s,"lanes":{"installer":{"status":"passed"},"agents":{"status":"passed"}}}\\n' \\
                                    "$run" "$candidate" "$prior" "$selection" "$status" "$cases" > "$job/report.json"
                            cp "$job/report.json" previous-run-report.json
                        fi
                        if [[ -n "$run" ]]; then
                            printf '{"schemaVersion":1,"runId":"%s","id":"install","target":"product","status":"PASS","reason":"Observed installation","evidence":["%s"]}\\n' \\
                                    "$run" "$job/report.json" > "$work/cases/2f941e82-edb9-498d-ae29-a78463aa55f1.json"
                        fi
                        [[ "$status" == passed ]]
                        ;;
                    *) exit 92 ;;
                esac
                """);
        assertTrue(gradle.toFile().setExecutable(true));
    }

    @Test void runsTheFullEmulatorWorkflowWithBothPackagesAndNoManualCommand() throws Exception {
        Result result = run("normal", "", "-PpreviousDmg=" + previous);
        assertEquals(List.of("prepareCandidateCheck", "unitTest", "integrationTest", "emulatorCheck"), calls());
        assertTrue(args("emulatorCheck").containsAll(List.of("-PcandidateDmg=" + candidate, "-PpreviousDmg=" + previous)));
        assertEquals(0, result.exit(), result.terminal().toString());
        assertTrue(result.terminal().get("fullAcceptance").getAsBoolean());
        Path emulatorReport = Path.of(result.emulator().get("emulatorReport").getAsString());
        var cases = RunFiles.read(emulatorReport).getAsJsonArray("cases");
        var actual = new ArrayList<String>();
        for (var row : cases) actual.add(row.getAsJsonObject().get("id").getAsString());
        assertEquals(List.of("installs", "updates", "uninstalls", "restores", "agentBehavior"), actual);
    }

    @Test void appliesTheSuiteAndMethodFilterOnlyToTheEmulatorStage() throws Exception {
        Result result = run("normal", "", "-PpreviousDmg=" + previous, "-Psuite=agent-pedestrian-warning",
                "--tests", "*AgentPedestrianWarning.hidesOffIconFromDrawer");
        assertEquals(List.of("prepareCandidateCheck", "unitTest", "integrationTest", "emulatorCheck"), calls());
        assertEquals(2, result.exit(), result.terminal().toString());
        assertTrue(args("emulatorCheck").containsAll(List.of("-Psuite=agent-pedestrian-warning",
                "--tests", "*AgentPedestrianWarning.hidesOffIconFromDrawer")));
        for (String task : List.of("prepareCandidateCheck", "unitTest", "integrationTest")) {
            assertFalse(args(task).contains("--tests"));
        }
        assertFalse(result.terminal().get("fullAcceptance").getAsBoolean());
    }

    @Test void continuesWithAnUnavailablePreviousDmgAndKeepsReleaseIncomplete() throws Exception {
        Files.delete(previous);
        Result result = run("normal", "", "-PpreviousDmg=" + previous);
        assertTrue(calls().contains("emulatorCheck"));
        assertFalse(args("emulatorCheck").contains("-PpreviousDmg=" + previous));
        assertEquals(2, result.exit(), result.terminal().toString());
        assertEquals("BLOCKED", result.emulator().get("status").getAsString());
    }

    @Test void keepsAnEmulatorFailureWhenThePreviousPackageIsMissing() throws Exception {
        Result result = run("failed", "");
        assertTrue(calls().contains("emulatorCheck"));
        assertEquals(1, result.exit(), result.terminal().toString());
        assertEquals("FAIL", result.emulator().get("status").getAsString());
    }

    @Test void cannotReuseAnEmulatorReportFromAnEarlierInvocation() throws Exception {
        Result first = run("normal", "", "-PpreviousDmg=" + previous);
        assertEquals(0, first.exit(), first.terminal().toString());
        Result second = run("no-report", "", "-PpreviousDmg=" + previous);
        assertEquals(1, second.exit(), second.terminal().toString());
        assertFalse(second.emulator().has("emulatorReport"));
        assertFalse(second.terminal().get("fullAcceptance").getAsBoolean());
    }

    @Test void refusesEarlierEmulatorReportPlacedInTheCurrentDirectory() throws Exception {
        Result first = run("normal", "", "-PpreviousDmg=" + previous);
        assertEquals(0, first.exit(), first.terminal().toString());
        Result second = run("stale-report", "", "-PpreviousDmg=" + previous);
        assertEquals(1, second.exit(), second.terminal().toString());
        assertTrue(second.emulator().has("emulatorReport"));
        assertFalse(second.terminal().get("fullAcceptance").getAsBoolean());
    }

    @Test void failedIntegrationNeverStartsTheEmulator() throws Exception {
        Result result = run("normal", "integrationTest", "-PpreviousDmg=" + previous);
        assertEquals(1, result.exit(), result.terminal().toString());
        assertEquals(List.of("prepareCandidateCheck", "unitTest", "integrationTest"), calls());
    }

    private Result run(String mode, String failStage, String... extra) throws Exception {
        var command = new ArrayList<>(List.of("bash", root.resolve("check-candidate").toString(), "--offline",
                "-PcandidateDmg=" + candidate, "-PproductPublicRoot=" + root.resolve("product.pem"),
                "-Pcargo=" + root.resolve("cargo"), "-Prustc=" + root.resolve("rustc"), "-PtrustScope=local-input"));
        command.addAll(List.of(extra));
        var process = HostProcess.runAt(root, root.resolve("wrapper.log"), command, 30000,
                Map.of("JAVA_HOME", System.getProperty("java.home"), "MODE", mode, "FAIL_STAGE", failStage));
        assertTrue(process.output().strip().startsWith("{"), "Candidate report missing, exit " + process.exit() + ": " + process.output());
        return new Result(process.exit(), RunFiles.parse(process.output().strip()));
    }

    private List<String> calls() throws Exception { return Files.readAllLines(root.resolve("calls")); }

    private List<String> args(String task) throws Exception { return Files.readAllLines(root.resolve(task + ".args")); }

    private static Path location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private record Result(int exit, JsonObject terminal) {
        JsonObject emulator() throws Exception {
            return RunFiles.read(Path.of(terminal.get("report").getAsString())).getAsJsonObject("layers")
                    .getAsJsonObject("emulator");
        }
    }
}
