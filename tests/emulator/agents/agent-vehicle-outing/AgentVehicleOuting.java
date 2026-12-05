package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.tests.RunFiles;

@ExtendWith(EmulatorFixture.class)
@CoversAgent(value = "vehicle-drive-outing", partial = true)
class AgentVehicleOuting {
    @Test
    void usesIndividualSettingsButtonAndHintAndRestoresStockOuting(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Outing Settings row case");
        System.out.println("Outing Settings row evidence: " + prepared.installer.verifyOutingSettingsRow(prepared.catalog));
    }

    @Test
    void editsAndRestoresTheOemPolicyWithoutCrossingTheSpeedThreshold(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Outing editor case");
        System.out.println("Outing editor evidence: " + prepared.installer.verifyOutingEditor(prepared.catalog));
    }

    @Test
    void readsPreviousModeToastAfterIndependentCanReadback(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Outing toast case");
        try {
            var evidence = prepared.installer.verifyOutingModeToast(prepared.catalog);
            RunFiles.read(evidence.resolve("toast.json"));
            System.out.println("Outing toast evidence: " + evidence);
        } catch (InstallerDriver.OutingStockThresholdUnavailable unavailable) {
            if (unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    void appliesThreePoliciesAtTheStockSpeedThreshold(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Outing case");
        try {
            System.out.println("Outing evidence: " + prepared.installer.verifyOuting(prepared.catalog));
        } catch (InstallerDriver.OutingStockThresholdUnavailable unavailable) {
            if (unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }
}
