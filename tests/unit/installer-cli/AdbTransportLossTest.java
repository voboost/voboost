package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.installer.cli.AdbTransportLoss.Kind;
import ru.voboost.tests.installer.cli.InstallerDriver.BootData;

class AdbTransportLossTest {
    private static final String INITIAL = "11111111-1111-1111-1111-111111111111";
    private static final String FIRST_REBOOT = "22222222-2222-2222-2222-222222222222";
    private static final String MANIFEST = "a".repeat(64);
    private static final String NATIVE = "b".repeat(64);

    @Test void installUsesTheFirstEnforcingBootAndRejectsTheWrongPackage() throws Exception {
        BootData initial = state(INITIAL, "uninstall", "c".repeat(64), "complete", 2, 20);
        BootData first = state(FIRST_REBOOT, "install", MANIFEST, "running", 1, 8);
        BootData admitted = new BootData(first.id(), false, first.enforcing(), first.operation(), first.evidence());
        assertEquals(MANIFEST, AdbTransportLoss.admit(Kind.INSTALL, initial, admitted, MANIFEST).transaction());
        assertThrows(IOException.class, () -> AdbTransportLoss.admit(Kind.INSTALL, initial, admitted, NATIVE));
        assertThrows(IOException.class, () -> AdbTransportLoss.admit(Kind.INSTALL, initial,
                state(INITIAL, "install", MANIFEST, "running", 1, 8), MANIFEST));
    }

    @Test void guiWaitsThroughStockAndRebootButRejectsAReplacementOrMissedBoundary() throws Exception {
        BootData initial = state(INITIAL, "uninstall", NATIVE, "complete", 2, 20);
        BootData pending = state(INITIAL, "install", MANIFEST, "reboot-required", 1, 7);
        assertNull(AdbTransportLoss.installBoundary(initial, initial, MANIFEST));
        assertNull(AdbTransportLoss.installBoundary(initial, pending, MANIFEST));
        assertNull(AdbTransportLoss.installBoundary(initial,
                new BootData(FIRST_REBOOT, false, true, pending.operation(), pending.evidence()), MANIFEST));

        BootData admitted = state(FIRST_REBOOT, "install", MANIFEST, "running", 1, 8);
        assertEquals(MANIFEST, AdbTransportLoss.installBoundary(initial, admitted, MANIFEST).transaction());
        for (BootData foreign : new BootData[] {
                state(INITIAL, "install", NATIVE, "running", 0, 5),
                state(FIRST_REBOOT, "install", NATIVE, "running", 1, 8),
                state(FIRST_REBOOT, "install", MANIFEST, "failed", 1, 8),
                state(FIRST_REBOOT, "install", MANIFEST, "reboot-required", 2, 8),
                state(FIRST_REBOOT, "install", MANIFEST, "complete", 2, 25) }) {
            assertThrows(IOException.class, () -> AdbTransportLoss.installBoundary(initial, foreign, MANIFEST));
        }
    }

    @Test void updateRequiresANewTransactionBeforeTheFirstReboot() throws Exception {
        BootData initial = state(INITIAL, "update", MANIFEST, "complete", 1, 31);
        assertEquals(NATIVE, AdbTransportLoss.admit(Kind.UPDATE, initial,
                state(INITIAL, "update", NATIVE, "running", 0, 8), MANIFEST).transaction());
        for (BootData wrong : new BootData[] {
                state(INITIAL, "update", MANIFEST, "running", 0, 8),
                state(FIRST_REBOOT, "update", NATIVE, "running", 0, 8),
                state(INITIAL, "update", NATIVE, "reboot-required", 1, 8),
                state(INITIAL, "uninstall", NATIVE, "running", 0, 8) }) {
            assertThrows(IOException.class, () -> AdbTransportLoss.admit(Kind.UPDATE, initial, wrong, MANIFEST));
        }
    }

    @Test void theOutageMustStayOnTheSameBootAndTransaction() throws Exception {
        var admitted = AdbTransportLoss.admit(Kind.UNINSTALL,
                state(INITIAL, "install", MANIFEST, "complete", 2, 31),
                state(INITIAL, "uninstall", NATIVE, "running", 0, 8), MANIFEST);
        assertEquals(9, AdbTransportLoss.during(Kind.UNINSTALL, admitted,
                state(INITIAL, "uninstall", NATIVE, "reboot-required", 1, 9)).sequence());
        for (BootData wrong : new BootData[] {
                state(FIRST_REBOOT, "uninstall", NATIVE, "running", 1, 9),
                state(INITIAL, "uninstall", MANIFEST, "running", 0, 9),
                state(INITIAL, "uninstall", NATIVE, "running", 0, 7),
                state(INITIAL, "uninstall", NATIVE, "failed", 0, 9) }) {
            assertThrows(IOException.class, () -> AdbTransportLoss.during(Kind.UNINSTALL, admitted, wrong));
        }
    }

    private static BootData state(String boot, String operation, String transaction, String outcome,
            int reboot, int sequence) {
        JsonObject report = new JsonObject();
        report.addProperty("bootId", boot);
        report.addProperty("operation", operation);
        report.addProperty("transactionId", transaction);
        report.addProperty("outcome", outcome);
        report.addProperty("rebootCount", reboot);
        report.addProperty("statusSequence", sequence);
        return new BootData(boot, true, true, report, Path.of("fixture"));
    }
}
