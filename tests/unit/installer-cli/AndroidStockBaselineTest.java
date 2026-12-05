package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.RunFiles;

class AndroidStockBaselineTest {
    private static final String SERIAL = "emulator-5574";
    private static final String BOOT = "fedcba98-7654-3210-fedc-ba9876543210";
    private static final String NEW_BOOT = "01234567-89ab-cdef-0123-456789abcdef";

    @Test void acceptsTheWireFixtureAndASecondIndependentlyIdentifiedBoot() throws IOException {
        for (String boot : List.of(BOOT, NEW_BOOT)) {
            String ready = boot(boot, SERIAL, "");
            String absence = envelope(SERIAL, fixture().replace(BOOT, boot));
            assertDoesNotThrow(() -> AndroidStockBaseline.require(SERIAL, boot, ready, absence, ready));
        }
    }

    @Test void requiresAllTenSurfacesIncludingPolicy() throws IOException {
        String ready = boot(BOOT, SERIAL, "");
        for (int index = 0; index < 9; index++) {
            JsonObject report = RunFiles.parse(fixture());
            String name = report.getAsJsonArray("checks").get(index).getAsJsonObject().get("name").getAsString();
            report.getAsJsonArray("checks").get(index).getAsJsonObject().addProperty("absent", false);
            assertThrowsExactly(IOException.class,
                    () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, envelope(SERIAL, report + "\n"), ready),
                    name);
        }
    }

    @Test void allowsThePolicyWitnessOnlyWhenBothBoundariesAndEveryOtherCheckAlreadyPassed() throws IOException {
        String ready = boot(BOOT, SERIAL, "");
        String body = fixture().replace("\"name\":\"policy\",\"absent\":true", "\"name\":\"policy\",\"absent\":false");
        String absence = envelope(SERIAL, body);
        assertThrowsExactly(AndroidStockBaseline.PolicyUnproved.class,
                () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, absence, ready));
        for (String invalid : List.of(boot(NEW_BOOT, SERIAL, ""), boot(BOOT, "emulator-5588", ""),
                boot(BOOT, SERIAL, "{}\n"), ready.replace("enforcing=Enforcing", "enforcing=Permissive"))) {
            assertThrowsExactly(IOException.class,
                    () -> AndroidStockBaseline.require(SERIAL, BOOT, invalid, absence, ready));
            assertThrowsExactly(IOException.class,
                    () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, absence, invalid));
        }
        String residual = envelope(SERIAL, body.replace("\"name\":\"root\",\"absent\":true",
                "\"name\":\"root\",\"absent\":false"));
        assertThrowsExactly(IOException.class,
                () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, residual, ready));
    }

    @Test void rejectsMissingReorderedDuplicateAndStringValuedChecks() throws IOException {
        String ready = boot(BOOT, SERIAL, "");

        JsonObject missing = RunFiles.parse(fixture());
        missing.getAsJsonArray("checks").remove(9);
        JsonObject reordered = RunFiles.parse(fixture());
        var reorderedChecks = reordered.getAsJsonArray("checks");
        reorderedChecks.add(reorderedChecks.remove(0));
        JsonObject duplicate = RunFiles.parse(fixture());
        var duplicateChecks = duplicate.getAsJsonArray("checks");
        duplicateChecks.set(9, duplicateChecks.get(0).deepCopy());
        JsonObject string = RunFiles.parse(fixture());
        string.getAsJsonArray("checks").get(9).getAsJsonObject().addProperty("absent", "true");

        for (JsonObject report : List.of(missing, reordered, duplicate, string)) {
            assertThrows(IOException.class,
                    () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, envelope(SERIAL, report + "\n"), ready));
        }
    }

    @Test void rejectsAnyActiveOrUnknownOperationAndNonEnforcingOrIncompleteBoot() throws IOException {
        String ready = boot(BOOT, SERIAL, "");
        String absence = envelope(SERIAL, fixture());
        for (String unproved : List.of(boot(BOOT, SERIAL, "{}\n"),
                boot(BOOT, SERIAL, "{\"operation\":\"update\",\"outcome\":\"unknown\"}\n"),
                ready.replace("enforcing=Enforcing", "enforcing=Permissive"),
                ready.replace("bootCompleted=1", "bootCompleted=0"))) {
            assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, unproved, absence, ready));
            assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, absence, unproved));
        }
    }

    @Test void bindsAllObservationsToTheExpectedSerialAndBoot() throws IOException {
        String ready = boot(BOOT, SERIAL, "");
        String absence = envelope(SERIAL, fixture());
        for (String other : List.of(boot(NEW_BOOT, SERIAL, ""), boot(BOOT, "emulator-5588", ""))) {
            assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, other, absence, ready));
            assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, absence, other));
        }
        assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, ready,
                envelope(SERIAL, fixture().replace(BOOT, NEW_BOOT)), ready));
        assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, ready,
                envelope("emulator-5588", fixture()), ready));
        assertThrows(IOException.class, () -> AndroidStockBaseline.require("emulator-5575", BOOT, ready, absence, ready));
        assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, "unknown", ready, absence, ready));
    }

    @Test void rejectsExtraMalformedAndNoncanonicalOutput() throws IOException {
        String ready = boot(BOOT, SERIAL, "");
        String absence = envelope(SERIAL, fixture());
        for (String output : List.of("", absence + "warning\n", "notice\n" + absence, absence + absence,
                absence.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1"),
                absence.replace("\"schemaVersion\":1", "\"schemaVersion\":\"1\""),
                absence.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"extra\":true"),
                envelope(SERIAL, fixture().replace("{\"schemaVersion\":1,", "{\"schemaVersion\":1, ")),
                envelope(SERIAL, fixture().stripTrailing()), envelope(SERIAL, " ".repeat(8192)))) {
            assertThrows(IOException.class, () -> AndroidStockBaseline.require(SERIAL, BOOT, ready, output, ready));
        }
    }

    private static String boot(String boot, String serial, String operation) {
        return envelope(serial, "bootCompleted=1\nbootId=" + boot + "\nenforcing=Enforcing\noperation:\n" + operation);
    }

    private static String envelope(String serial, String body) {
        JsonObject value = new JsonObject();
        value.addProperty("schemaVersion", 1);
        value.addProperty("serial", serial);
        value.addProperty("body", body);
        return value + "\n";
    }

    private static String fixture() throws IOException {
        return Files.readString(Path.of("release/fixtures/wire/uninstall-absence.json"));
    }
}
