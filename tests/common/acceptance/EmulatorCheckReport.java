package ru.voboost.tests;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Machine-readable outcomes for one emulatorCheck invocation. */
public final class EmulatorCheckReport {
    public record Case(String id, String role, List<String> agents, boolean partial) {
        public Case(String id, String role, List<String> agents) {
            this(id, role, agents, false);
        }
    }

    public record Outcome(String status, String diagnostic) {
        public Outcome {
            if (diagnostic != null) {
                diagnostic = diagnostic.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').strip();
                diagnostic = diagnostic.substring(0, Math.min(768, diagnostic.length()));
            }
        }
    }

    /** How much of a function one scenario proves. A placeholder scenario proves nothing until it is written. */
    public enum Coverage { COMPLETE, PARTIAL, PLACEHOLDER }

    /** Coverage of one function. A complete proof can still cover only part of the agent. */
    public record CaseCoverage(String id, Coverage coverage, String reason) {
        public CaseCoverage(String id, Coverage coverage) {
            this(id, coverage, null);
        }

        public CaseCoverage {
            Objects.requireNonNull(coverage);
            if (coverage == Coverage.PLACEHOLDER ? reason == null || reason.isBlank() : reason != null)
                throw new IllegalArgumentException("Only a placeholder proof names what its scenario still misses");
        }
    }

    public record Function(String id, String agent, List<CaseCoverage> proofs) {
        public Function {
            proofs = List.copyOf(proofs);
        }

        public List<String> cases() {
            return proofs.stream().map(CaseCoverage::id).toList();
        }

        /** What a placeholder scenario still needs, or null when every proof is a real scenario. */
        public String gap() {
            return proofs.stream().filter(proof -> proof.coverage() == Coverage.PLACEHOLDER)
                    .map(CaseCoverage::reason).findFirst().orElse(null);
        }
    }

    public static JsonObject summarize(List<Case> selected, Map<String, Outcome> outcomes,
            List<String> packagedAgents, boolean full, String failure) {
        return summarize(selected, outcomes, packagedAgents, List.of(), full, failure);
    }

    public static JsonObject progress(String session, List<Case> selected, Map<String, Outcome> outcomes) {
        var report = new JsonObject();
        report.addProperty("schemaVersion", 1);
        report.addProperty("kind", "case-progress");
        report.addProperty("session", session);
        report.add("cases", caseRows(selected, outcomes));
        return report;
    }

    public static JsonObject summarize(List<Case> selected, Map<String, Outcome> outcomes,
            List<String> packagedAgents, List<Function> required, boolean full, String failure) {
        var functions = new JsonObject();
        var casesById = new java.util.HashMap<String, Case>();
        selected.forEach(test -> casesById.put(test.id(), test));
        for (Function function : required) {
            var item = new JsonObject();
            var proofCases = new JsonArray();
            function.cases().forEach(proofCases::add);
            if (function.agent() != null) item.addProperty("agent", function.agent());
            item.add("cases", proofCases);
            item.addProperty("status", functionStatus(function, casesById, outcomes, full));
            String gap = function.gap();
            if (gap != null) item.addProperty("diagnostic", gap);
            if (functions.has(function.id())) throw new IllegalArgumentException("duplicate function " + function.id());
            functions.add(function.id(), item);
        }
        // A placeholder outcome describes an unfinished scenario, never the agent's coverage.
        Set<String> placeholders = required.stream().flatMap(function -> function.proofs().stream())
                .filter(proof -> proof.coverage() == Coverage.PLACEHOLDER).map(CaseCoverage::id)
                .collect(java.util.stream.Collectors.toSet());
        var coverage = new JsonObject();
        for (String agent : packagedAgents) {
            var matching = selected.stream()
                    .filter(test -> test.agents().contains(agent) && !placeholders.contains(test.id())).toList();
            String status = worst(matching.stream().map(test -> outcome(test, outcomes)).toList());
            var requiredStatuses = required.stream().filter(function -> agent.equals(function.agent()))
                    .map(function -> functions.getAsJsonObject(function.id()).get("status").getAsString()).toList();
            if (!requiredStatuses.isEmpty()) {
                status = worst(List.of(status, worst(requiredStatuses)));
            } else if (matching.isEmpty()) {
                status = "uncovered";
            } else if ("passed".equals(status) && matching.stream().allMatch(Case::partial)) {
                status = "partial";
            }
            coverage.addProperty(agent, status);
        }
        boolean passed = !selected.isEmpty() && selected.stream().allMatch(test -> "passed".equals(outcome(test, outcomes)))
                && (!full || coverage.entrySet().stream()
                        .allMatch(entry -> "passed".equals(entry.getValue().getAsString()))
                    && functions.entrySet().stream()
                        .allMatch(entry -> "passed".equals(entry.getValue().getAsJsonObject().get("status").getAsString())));
        String status = failure != null || outcomes.values().stream().anyMatch(value -> "failed".equals(value.status()))
                ? "failed" : passed ? "passed" : "incomplete";
        var report = new JsonObject();
        report.addProperty("schemaVersion", 1);
        report.addProperty("selection", full ? "all" : "focused");
        report.addProperty("status", status);
        if (failure != null) report.addProperty("diagnostic", failure);
        report.add("cases", caseRows(selected, outcomes));
        report.add("agents", coverage);
        report.add("functions", functions);
        return report;
    }

    private static JsonArray caseRows(List<Case> selected, Map<String, Outcome> outcomes) {
        var cases = new JsonArray();
        for (Case test : selected) {
            var item = new JsonObject();
            item.addProperty("id", test.id());
            item.addProperty("role", test.role());
            item.addProperty("status", outcome(test, outcomes));
            Outcome observed = outcomes.get(test.id());
            if (observed != null && observed.diagnostic() != null && !observed.diagnostic().isBlank())
                item.addProperty("diagnostic", observed.diagnostic());
            if (test.partial()) item.addProperty("partialCoverage", true);
            var agents = new JsonArray();
            test.agents().forEach(agents::add);
            item.add("agents", agents);
            cases.add(item);
        }
        return cases;
    }

    private static String functionStatus(Function function, Map<String, Case> cases,
            Map<String, Outcome> outcomes, boolean full) {
        if (function.proofs().isEmpty()) return "uncovered";
        return worst(function.proofs().stream().map(proof -> {
            if (proof.coverage() == Coverage.PLACEHOLDER) return "uncovered";
            Case test = cases.get(proof.id());
            if (test == null) return full ? "uncovered" : "not-run";
            String status = outcome(test, outcomes);
            return "passed".equals(status) && proof.coverage() == Coverage.PARTIAL ? "partial" : status;
        }).toList());
    }

    private static String outcome(Case test, Map<String, Outcome> outcomes) {
        Outcome value = outcomes.get(test.id());
        return value == null ? "not-run" : value.status();
    }

    private static String worst(List<String> statuses) {
        for (String status : List.of("failed", "blocked", "uncovered", "not-run", "skipped", "partial")) {
            if (statuses.contains(status)) return status;
        }
        return "passed";
    }

    private EmulatorCheckReport() {}
}
