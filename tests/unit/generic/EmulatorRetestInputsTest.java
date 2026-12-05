package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.EmulatorPreparation.Candidate;

class EmulatorRetestInputsTest {
    @TempDir Path directory;

    @Test void retestRejectsCandidateSubstitutionEvenWithTheSameReleaseIdentity() {
        var current = candidate("candidate.dmg", "current-manifest", "current-catalog");
        var report = report(current, null);
        assertDoesNotThrow(() -> EmulatorRun.requireRetainedPackages(report, current, null, false));

        var differentPath = candidate("other.dmg", "current-manifest", "current-catalog");
        var differentManifest = candidate("candidate.dmg", "different-manifest", "current-catalog");
        var differentCatalog = candidate("candidate.dmg", "current-manifest", "different-catalog");
        for (var replacement : new Candidate[]{differentPath, differentManifest, differentCatalog}) {
            var error = assertThrows(IOException.class,
                    () -> EmulatorRun.requireRetainedPackages(report, replacement, null, false));
            assertTrue(error.getMessage().contains("original verified candidate DMG"));
        }
    }

    @Test void retestBindsTheOriginalPredecessorWhenTheCasesUseIt() {
        var current = candidate("candidate.dmg", "current-manifest", "current-catalog");
        var previous = candidate("previous.dmg", "previous-manifest", "previous-catalog");
        var report = report(current, previous);
        assertDoesNotThrow(() -> EmulatorRun.requireRetainedPackages(report, current, previous, true));
        assertDoesNotThrow(() -> EmulatorRun.requireRetainedPackages(report, current, null, false));

        var replacement = candidate("previous.dmg", "other-previous-manifest", "previous-catalog");
        assertThrows(IOException.class, () -> EmulatorRun.requireRetainedPackages(report, current, replacement, true));
        assertThrows(IOException.class, () -> EmulatorRun.requireRetainedPackages(report, current, null, true));
        var withoutPrevious = report(current, null);
        assertThrows(IOException.class,
                () -> EmulatorRun.requireRetainedPackages(withoutPrevious, current, previous, true));
    }

    @Test void aLegacyPathOnlyPredecessorCannotAuthorizeAnUpdateRetest() {
        var current = candidate("candidate.dmg", "current-manifest", "current-catalog");
        var previous = candidate("previous.dmg", "previous-manifest", "previous-catalog");
        var report = report(current, previous);
        report.remove("previousManifest");
        report.remove("previousCatalog");

        assertDoesNotThrow(() -> EmulatorRun.requireRetainedPackages(report, current, null, false));
        var error = assertThrows(IOException.class,
                () -> EmulatorRun.requireRetainedPackages(report, current, previous, true));
        assertTrue(error.getMessage().contains("no verified previous DMG identity"));
    }

    @Test void failureBeforeCandidateAdmissionStillRecordsTheRequestedCheckRunId() throws Exception {
        String runId = "f799cd57-6632-48f0-a58a-c674c72f914f";
        var properties = Map.of(
                "candidateDmg", directory.resolve("missing.dmg").toString(),
                "checkRunId", runId,
                "emulatorDryRun", "false",
                "emulatorLeaseRoot", directory.resolve("shared-leases").toString(),
                "emulatorSuite", "agent-vehicle-restore-seats",
                "emulatorTests", "*AgentVehicleRestoreSeats*",
                "testWorkDir", directory.toString());
        withProperties(properties, () -> {
            var error = assertThrows(IOException.class, () -> EmulatorRun.main(new String[]{"check"}));
            assertTrue(error.getMessage().contains("candidateDmg"));
        });

        try (var runs = Files.list(directory.resolve("lifecycle"))) {
            Path run = runs.findFirst().orElseThrow();
            var summary = RunFiles.read(run.resolve("report.json"));
            assertEquals(runId, summary.get("runId").getAsString());
            assertEquals("failed", summary.get("status").getAsString());
            assertTrue(summary.getAsJsonObject("lanes").isEmpty());
        }
    }

    @Test void migrationRejectsTestSelectionOptionsBeforeOpeningTheSharedRoot() throws Exception {
        Path machine = Files.createDirectory(directory.resolve("machine"));
        Path report = RunFiles.directory(directory.resolve("old-report"));
        Path work = report.resolve("old-run");
        var old = ProductRun.open(report.resolve("machine-locks"), machine, work);
        assertThrows(IOException.class, old::close);
        for (var option : List.of(Map.of("emulatorDryRun", "true"), Map.of("emulatorTests", "*"),
                Map.of("emulatorSuite", "generic"))) {
            Path shared = directory.resolve(option.keySet().iterator().next());
            var properties = new HashMap<>(option);
            properties.put("machine", machine.toString());
            properties.put("resumeRun", work.toString());
            properties.put("testWorkDir", report.toString());
            properties.put("emulatorLeaseRoot", shared.toString());
            withProperties(properties, () -> {
                var failure = assertThrows(IOException.class, () -> EmulatorRun.main(new String[]{"migrate-owner"}));
                assertTrue(failure.getMessage().contains("test selection"));
                assertFalse(Files.exists(shared));
            });
        }
    }

    private static void withProperties(Map<String, String> properties, Runnable action) {
        var original = new HashMap<String, String>();
        try {
            properties.forEach((key, value) -> original.put(key, System.setProperty(key, value)));
            action.run();
        } finally {
            original.forEach((key, value) -> {
                if (value == null) System.clearProperty(key);
                else System.setProperty(key, value);
            });
        }
    }

    private Candidate candidate(String file, String manifest, String catalog) {
        return new Candidate(directory.resolve(file), null, null, manifest, "1.0.0-beta1", catalog);
    }

    private static JsonObject report(Candidate current, Candidate previous) {
        var record = new JsonObject();
        record.addProperty("candidate", current.file().toString());
        record.addProperty("manifest", current.manifest());
        record.addProperty("catalog", current.catalog());
        if (previous != null) {
            record.addProperty("previous", previous.file().toString());
            record.addProperty("previousManifest", previous.manifest());
            record.addProperty("previousCatalog", previous.catalog());
        }
        return record;
    }
}
