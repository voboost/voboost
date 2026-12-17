package ru.voboost.tests;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

/** Sequential product verification; a failed prerequisite never starts the guest. */
public final class CandidateRoute {
    private static final List<String> COMPONENTS = List.of("unitComponents", "unitAgents", "unitApp", "unitInject", "unitInjectNative",
        "unitInstaller", "unitInstallerNode", "unitInstallerRust", "unitRelease", "unitProductTools");
    private static final String EMULATOR = "emulatorCheck";
    private static final List<String> PROPERTIES = List.of("candidateDmg", "previousDmg", "productPublicRoot",
        "trustScope", "cargo", "rustc", "voyemu", "machine", "machineName", "scenario", "withCluster",
        "prepareExisting", "suite");
    private CandidateRoute() {}
    private record Stage(GateStatus status, JsonObject json) {}

    public static void main(String[] args) {
        try { System.exit(run(args)); }
        catch (Exception failure) {
            JsonObject error = new JsonObject(); error.addProperty("verdict", "BLOCKED"); error.addProperty("fullAcceptance", false);
            error.addProperty("reason", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
            System.out.println(error); System.exit(2);
        }
    }
    static int run(String[] args) throws Exception {
        Map<String, String> options = new LinkedHashMap<>();
        boolean offline = false;
        String tests = null;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--offline")) { offline = true; continue; }
            if (arg.equals("--tests") || arg.startsWith("--tests=")) {
                String filter = arg.equals("--tests") ? (++i < args.length ? args[i] : "") : arg.substring(8);
                if (tests != null || filter.isBlank() || filter.startsWith("-"))
                    throw new IOException("One nonempty --tests filter is allowed");
                tests = filter;
                continue;
            }
            if (!arg.startsWith("-P") || !arg.contains("="))
                throw new IOException("Only -Pkey=value, --offline and --tests are accepted");
            int split = arg.indexOf('='); String key = arg.substring(2, split), value = arg.substring(split + 1);
            if (!PROPERTIES.contains(key) || value.isBlank() || options.putIfAbsent(key, value) != null) throw new IOException("Unknown, empty or repeated input: " + key);
        }
        for (String key : List.of("candidateDmg", "productPublicRoot", "cargo", "rustc")) {
            String value = options.get(key);
            if (value == null || !Path.of(value).isAbsolute() || !Files.isRegularFile(Path.of(value), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Absolute existing " + key + " required");
        }
        if (!"local-input".equals(options.get("trustScope"))) throw new IOException("Explicit trustScope=local-input required; source provenance is a separate gate");
        if (options.containsKey("withCluster") && !"true".equals(options.get("withCluster")))
            throw new IOException("The candidate route enables QNX for product tests");
        Path candidate = Path.of(options.get("candidateDmg")).toRealPath();
        BasicFileAttributes before = Files.readAttributes(candidate, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        options.put("candidateDmg", candidate.toString());
        String requestedPrevious = options.remove("previousDmg");
        Path previous = requestedPrevious == null ? null : Path.of(requestedPrevious);
        if (previous != null && !previous.isAbsolute()) throw new IOException("Absolute previousDmg required");
        if (previous != null && (!Files.isRegularFile(previous, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(previous)))
            previous = null;
        BasicFileAttributes previousBefore = null;
        if (previous != null) {
            previous = previous.toRealPath();
            previousBefore = Files.readAttributes(previous, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            options.put("previousDmg", previous.toString());
        }
        Path root = Path.of("").toRealPath();
        String runId = UUID.randomUUID().toString();
        Path reports = root.resolve("build/candidate-check"); Files.createDirectories(reports);
        Path work = RunFiles.directory(reports.resolve(runId));
        JsonObject report = new JsonObject(); report.addProperty("schemaVersion", 1); report.addProperty("runId", runId);
        report.addProperty("startedAt", Instant.now().toString()); report.addProperty("candidate", candidate.toString());
        report.addProperty("candidateSize", before.size()); report.addProperty("fullAcceptance", false);
        if (requestedPrevious != null) report.addProperty("previousDmg", requestedPrevious);
        report.addProperty("previousDmgAvailable", previousBefore != null);
        report.addProperty("verdict", "BLOCKED");
        JsonObject stages = new JsonObject(); report.add("layers", stages);
        Path result = work.resolve("report.json"); RunFiles.write(result, report);
        try {
            Stage unit = stage(root, work, runId, "unitTest", options, offline, null);
            stages.add("unit", unit.json()); RunFiles.write(result, report);
            Stage integration = unit.status() == GateStatus.PASS ? stage(root, work, runId, "integrationTest", options, offline, null)
                : skipped("unit prerequisite did not pass");
            stages.add("integration", integration.json()); RunFiles.write(result, report);
            Stage emulator = integration.status() == GateStatus.PASS ? stage(root, work, runId, EMULATOR, options, offline, tests)
                : skipped("integration prerequisite did not pass");
            stages.add("emulator", emulator.json());
            Path catalog = work.resolve("integrationTest/candidate-agents.json");
            if (Files.isRegularFile(catalog, LinkOption.NOFOLLOW_LINKS)) {
                AcceptancePlan plan = AcceptancePlan.read(root.resolve("release/beta1-functional-plan.json"), catalog);
                AcceptanceReport acceptance = new AcceptanceReport(plan);
                acceptance.identify(runId, candidate, candidate.toString() + "@" + before.size() + ":" + before.lastModifiedTime(),
                    options.getOrDefault("machineName", options.getOrDefault("machine", "configured Voyemu machine")));
                acceptance.prerequisite(AcceptanceReport.Prerequisite.UNIT, outcome(unit, work.resolve("unitTest/result.json")));
                acceptance.prerequisite(AcceptanceReport.Prerequisite.CANDIDATE, outcome(integration, work.resolve("integrationTest/result.json")));
                acceptance.prerequisite(AcceptanceReport.Prerequisite.ENVIRONMENT, outcome(emulator, work.resolve(EMULATOR).resolve("result.json")));
                for (String layer : List.of("integrationTest", EMULATOR)) {
                    for (JsonObject record : records(work.resolve(layer), runId)) {
                        List<Path> files = new ArrayList<>();
                        for (var file : record.getAsJsonArray("evidence")) files.add(Path.of(file.getAsString()));
                        AcceptancePlan.Key key = new AcceptancePlan.Key(record.get("id").getAsString(), record.get("target").getAsString());
                        GateStatus status = GateStatus.valueOf(record.get("status").getAsString());
                        if (status == GateStatus.NOT_APPLICABLE && layer.equals(EMULATOR) && files.size() == 1) {
                            try {
                                acceptance.recordVerifiedAbsence(InventoryProof.read(files.get(0), work.resolve(layer), runId, candidate, key));
                            } catch (IOException invalidProof) {
                                acceptance.record(key, new AcceptanceReport.Result(GateStatus.BLOCKED, "Unverified applicability exclusion: " + invalidProof.getMessage(), List.of()));
                            }
                        } else {
                            acceptance.record(key, importedResult(status, record.get("reason").getAsString(), files));
                        }
                    }
                }
                acceptance.cleanup(emulator.status() == GateStatus.PASS ? outcome(emulator, work.resolve(EMULATOR).resolve("result.json"))
                    : new AcceptanceReport.Result(GateStatus.BLOCKED, "Complete runtime cleanup acceptance unavailable", List.of()));
                JsonObject accepted = acceptance.json();
                report.add("acceptance", accepted); report.addProperty("verdict", acceptance.verdict().name());
                report.addProperty("fullAcceptance", accepted.get("fullAcceptance").getAsBoolean());
            } else {
                boolean failed = List.of(unit, integration, emulator).stream().anyMatch(value -> value.status() == GateStatus.FAIL);
                report.addProperty("verdict", failed ? "FAIL" : "BLOCKED");
                report.addProperty("reason", unit.status() != GateStatus.PASS ? "Unit prerequisite failed; integration and emulator were not dispatched"
                    : "Verified candidate catalog unavailable; no functional coverage can be admitted");
            }
            boolean candidateChanged = changed(candidate, before);
            if (candidateChanged || previous != null && changed(previous, previousBefore)) {
                report.addProperty("verdict", "FAIL"); report.addProperty("fullAcceptance", false);
                report.addProperty("reason", candidateChanged ? "Candidate changed during verification"
                        : "Previous DMG changed during verification");
            }
        } catch (Exception failure) {
            report.addProperty("verdict", "FAIL"); report.addProperty("fullAcceptance", false); report.addProperty("reason", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            report.addProperty("completedAt", Instant.now().toString()); RunFiles.write(result, report);
        }
        JsonObject terminal = new JsonObject(); terminal.addProperty("verdict", report.get("verdict").getAsString());
        terminal.addProperty("fullAcceptance", report.get("fullAcceptance").getAsBoolean()); terminal.addProperty("report", result.toString()); System.out.println(terminal);
        return report.get("fullAcceptance").getAsBoolean() ? 0 : "FAIL".equals(report.get("verdict").getAsString()) ? 1 : 2;
    }

    private static boolean changed(Path artifact, BasicFileAttributes before) throws IOException {
        if (!Files.isRegularFile(artifact, LinkOption.NOFOLLOW_LINKS)) return true;
        var after = Files.readAttributes(artifact, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        return !Objects.equals(before.fileKey(), after.fileKey()) || before.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime());
    }

    private static Stage stage(Path root, Path work, String runId, String task, Map<String, String> options,
            boolean offline, String tests) throws Exception {
        Path directory = RunFiles.directory(work.resolve(task));
        List<String> command = new ArrayList<>(List.of(root.resolve("tests/gradlew").toString(), "-p", "tests", task, "--rerun-tasks", "--console=plain"));
        if (offline) command.add("--offline");
        boolean emulator = task.equals(EMULATOR);
        boolean full = tests == null && "all".equals(options.getOrDefault("suite", "all"));
        options.forEach((key, value) -> {
            if (emulator || !key.equals("previousDmg") && !key.equals("suite")) command.add("-P" + key + "=" + value);
        });
        if (emulator && tests != null) command.addAll(List.of("--tests", tests));
        if (!emulator || full) command.add("-PcheckRunId=" + runId);
        command.add("-PcheckWorkDir=" + directory);
        Path log = directory.resolve("gradle.log"); long started = System.currentTimeMillis();
        Map<String, String> environment = new java.util.HashMap<>(); environment.put("TMPDIR", directory.toString());
        String sdk = System.getenv("ANDROID_SDK_ROOT") == null ? System.getenv("ANDROID_HOME") : System.getenv("ANDROID_SDK_ROOT");
        if (sdk != null) { environment.put("ANDROID_SDK_ROOT", sdk); environment.put("ANDROID_HOME", sdk); }
        HostProcess.Result process = HostProcess.runAt(root, log, command, 3600000, environment);
        if (emulator) return emulatorStage(directory, log, process.exit(), options, runId, full);
        int testCount = 0, failures = 0, errors = 0, skipped = 0;
        Path xml = root.resolve("tests/build/test-results/" + task);
        if (Files.isDirectory(xml)) {
            try (var entries = Files.list(xml)) {
                for (Path file : entries.filter(path -> path.getFileName().toString().matches("TEST-.*\\.xml")).toList()) {
                    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.getLastModifiedTime(file).toMillis() < started) continue;
                    var factory = DocumentBuilderFactory.newInstance();
                    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                    factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, ""); factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
                    var suite = factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
                    testCount += Integer.parseInt(suite.getAttribute("tests")); failures += Integer.parseInt(suite.getAttribute("failures"));
                    errors += Integer.parseInt(suite.getAttribute("errors")); skipped += Integer.parseInt(suite.getAttribute("skipped"));
                }
            }
        }
        boolean components = true; JsonArray componentProblems = new JsonArray();
        if (task.equals("unitTest")) {
            for (String name : COMPONENTS) {
                Path file = root.resolve("tests/build/reports/unit-components/" + name + ".json");
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) { components = false; continue; }
                JsonObject current = RunFiles.read(file);
                Path retained = RunFiles.directory(directory.resolve("components"));
                RunFiles.write(retained.resolve(name + ".json"), current);
                Path raw = root.resolve("tests/build/reports/unit-components/" + name + ".log");
                if (Files.isRegularFile(raw, LinkOption.NOFOLLOW_LINKS)) Files.copy(raw, retained.resolve(name + ".log"));
                boolean passed = current.has("runId") && runId.equals(current.get("runId").getAsString()) && "PASS".equals(current.get("status").getAsString());
                components &= passed;
                if (!passed) { JsonObject problem = new JsonObject(); problem.addProperty("task", name);
                    problem.addProperty("status", current.get("status").getAsString()); problem.addProperty("log", retained.resolve(name + ".log").toString()); componentProblems.add(problem); }
            }
        }
        GateStatus status = process.exit() == 0 && testCount > 0 && failures == 0 && errors == 0 && skipped == 0 && components ? GateStatus.PASS : GateStatus.FAIL;
        JsonArray missing = new JsonArray();
        if (task.equals("integrationTest") && status == GateStatus.PASS) {
            List<JsonObject> observed = records(directory, runId);
            for (var requirement : RunFiles.read(root.resolve("release/beta1-functional-plan.json")).getAsJsonArray("integrationCases")) {
                JsonObject item = requirement.getAsJsonObject(); if (!item.get("required").getAsBoolean()) continue;
                long matches = observed.stream().filter(row -> item.get("id").equals(row.get("id"))
                    && "product".equals(row.get("target").getAsString()) && "PASS".equals(row.get("status").getAsString())).count();
                if (matches != 1) missing.add(item.get("id"));
            }
            if (!missing.isEmpty()) status = GateStatus.BLOCKED;
        }
        JsonObject result = new JsonObject(); result.add("missingRequiredCases", missing); result.addProperty("status", status.name()); result.addProperty("task", task);
        result.addProperty("exitCode", process.exit()); result.addProperty("tests", testCount); result.addProperty("failures", failures);
        result.addProperty("errors", errors); result.addProperty("skipped", skipped); result.addProperty("componentSuitesPassed", components); result.add("componentProblems", componentProblems); result.addProperty("log", log.toString());
        RunFiles.write(directory.resolve("result.json"), result);
        return new Stage(status, result);
    }
    private static Stage emulatorStage(Path directory, Path log, int exit, Map<String, String> options,
            String runId, boolean full) throws IOException {
        JsonObject result = new JsonObject();
        result.addProperty("task", EMULATOR);
        result.addProperty("exitCode", exit);
        result.addProperty("log", log.toString());
        GateStatus status = GateStatus.FAIL;
        String reason = "No unique current emulator report";
        Path lifecycle = directory.resolve("lifecycle");
        List<Path> jobs = List.of();
        if (Files.isDirectory(lifecycle, LinkOption.NOFOLLOW_LINKS)) {
            try (var entries = Files.list(lifecycle)) {
                jobs = entries.filter(path -> path.getFileName().toString().matches("check-[0-9]+")
                        && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).toList();
            }
        }
        if (jobs.size() == 1) {
            Path report = jobs.get(0).resolve("report.json");
            if (Files.isRegularFile(report, LinkOption.NOFOLLOW_LINKS)) {
                result.addProperty("emulatorReport", report.toString());
                JsonObject observed = RunFiles.read(report);
                String expectedSelection = full ? "all" : "focused";
                String candidate = reportText(observed, "candidate");
                String previous = reportText(observed, "previous");
                String verdict = reportText(observed, "status");
                var schema = observed.get("schemaVersion");
                if (schema == null || !schema.isJsonPrimitive() || !schema.getAsJsonPrimitive().isNumber()
                        || !"1".equals(schema.getAsString())
                        || !expectedSelection.equals(reportText(observed, "selection"))
                        || full && !runId.equals(reportText(observed, "runId"))) {
                    reason = "Emulator report schema, selection or run identity differs";
                } else if ("failed".equals(verdict)) {
                    reason = "Emulator workflow failed";
                } else if ((full || candidate != null) && !options.get("candidateDmg").equals(candidate)
                        || (previous != null || full && "passed".equals(verdict))
                            && !Objects.equals(options.get("previousDmg"), previous)) {
                    reason = "Emulator report package identity differs";
                } else if ("incomplete".equals(verdict)
                        || "passed".equals(verdict) && exit == 0 && (!full || previous == null)) {
                    status = GateStatus.BLOCKED;
                    reason = !full ? "Focused emulator selection cannot complete candidate verification"
                            : previous == null ? "Emulator coverage incomplete without a verified previous DMG"
                            : "Emulator coverage incomplete";
                } else if (exit == 0 && "passed".equals(verdict) && passedEmulatorWork(observed)) {
                    status = GateStatus.PASS;
                    reason = "Full emulator workflow passed";
                } else {
                    reason = "Emulator exit or execution evidence does not confirm success";
                }
            }
        }
        result.addProperty("status", status.name());
        result.addProperty("reason", reason);
        RunFiles.write(directory.resolve("result.json"), result);
        return new Stage(status, result);
    }

    private static boolean passedEmulatorWork(JsonObject observed) {
        var cases = observed.getAsJsonArray("cases");
        var lanes = observed.getAsJsonObject("lanes");
        if (cases == null || cases.isEmpty() || lanes == null || lanes.size() == 0) return false;
        for (var item : cases) if (!"passed".equals(reportText(item.getAsJsonObject(), "status"))) return false;
        return lanes.entrySet().stream().allMatch(entry -> "passed".equals(reportText(entry.getValue().getAsJsonObject(), "status")));
    }

    private static String reportText(JsonObject value, String key) {
        var field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : null;
    }

    static AcceptanceReport.Result importedResult(GateStatus status, String reason, List<Path> files) {
        if (status == GateStatus.NOT_APPLICABLE)
            return new AcceptanceReport.Result(GateStatus.BLOCKED, "Unverified applicability exclusion: " + reason, files);
        return new AcceptanceReport.Result(status, reason, files);
    }
    private static AcceptanceReport.Result outcome(Stage stage, Path file) {
        return new AcceptanceReport.Result(stage.status(), "Current-run " + stage.status().name(),
            Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? List.of(file) : List.of());
    }
    static List<JsonObject> records(Path work, String runId) throws IOException {
        Path directory = work.resolve("cases");
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
        RunFiles.directory(directory);
        List<JsonObject> records = new ArrayList<>();
        try (var paths = Files.list(directory)) {
            for (Path file : paths.toList()) {
                if (records.size() >= 16384 || !file.getFileName().toString().matches("[0-9a-f-]{36}\\.json")) throw new IOException("invalid case record inventory");
                JsonObject value = RunFiles.read(file);
                if (!value.keySet().equals(java.util.Set.of("schemaVersion", "runId", "id", "target", "status", "reason", "evidence"))
                        || !"1".equals(value.get("schemaVersion").getAsString()) || !runId.equals(value.get("runId").getAsString()))
                    throw new IOException("case evidence belongs to another run or schema");
                records.add(value);
            }
        }
        return records;
    }
    private static Stage skipped(String reason) {
        JsonObject value = new JsonObject(); value.addProperty("status", "NOT_RUN"); value.addProperty("reason", reason);
        return new Stage(GateStatus.NOT_RUN, value);
    }
}
