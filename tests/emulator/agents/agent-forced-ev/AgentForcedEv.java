package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@Order(4)
@ExtendWith(EmulatorFixture.class)
@ru.voboost.voyemu.CoversAgent("vehicle-drive-forced-ev")
class AgentForcedEv {
    @Test
    void returnsDirectlyToForcedEvFromSave(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the FEV case");
        prepared.installer.verifyForcedEvReturn(prepared.catalog);
    }

    @Test
    void preservesExplicitVehicleSettingsOnAndOff(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the FEV case");
        System.out.println("FEV VehicleSetting evidence: " + prepared.installer.verifyForcedEvOem(prepared.catalog));
    }

    @Test
    @ru.voboost.voyemu.CoversAgent({"vehicle-drive-forced-ev", "vehicle-drive-pedestrian-warning"})
    void restoresWithPedestrianWarningWithinFiveSeconds(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the cold vehicle startup case");
        try {
            System.out.println("Vehicle cold startup evidence: " + prepared.installer.verifyVehicleColdStartup(prepared.catalog));
        } catch (IOException failure) {
            try {
                failure.addSuppressed(new IOException("Device diagnostics: "
                        + prepared.installer.captureDiagnosticLogs("vehicle-cold-startup-failure")));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                failure.addSuppressed(interrupted);
            }
            throw failure;
        }
    }

    @Test
    void preservesSelectionAndKeepsExplicitOffAcrossRestarts(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the FEV case");
        prepared.installer.verifyForcedEv(prepared.catalog);
    }
}
