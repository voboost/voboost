package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentVehicleDisplayAutoLift {
    // Verify the row lifecycle without sending an auto-lift command.
    @Test
    @ru.voboost.voyemu.CoversAgent(value = "vehicle-display-auto-lift", partial = true)
    void showsTheCanValueInTheOemRowAndHidesTheRowWhenDisabled(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the automatic display-lift case");
        try {
            System.out.println("Automatic display-lift row evidence: " + prepared.installer.verifyAutoLift(prepared.catalog));
        } catch (InstallerDriver.AutoLiftBlocked unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @ru.voboost.voyemu.CoversAgent(value = "vehicle-display-auto-lift", partial = true)
    void changesTheOemSettingAndRetainsItAcrossDisplayOffAndOn(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the automatic display-lift case");
        try {
            System.out.println("Automatic display-lift update and power evidence: "
                    + prepared.installer.verifyAutoLiftToggleAndPowerCycle(prepared.catalog));
        } catch (InstallerDriver.AutoLiftBlocked unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @ru.voboost.voyemu.CoversAgent(value = "vehicle-display-auto-lift", partial = true)
    void restoresTheSettingAfterColdBoot() {
        throw EmulatorFixture.blocked("The A9 CAN fixture's PEPS persistence allowlist omits SCREEN_AUTO_LIFT_CTRL.");
    }

    @Test
    @ru.voboost.voyemu.CoversAgent(value = "vehicle-display-auto-lift", partial = true)
    void movesThePanelOnPowerEdges() {
        throw EmulatorFixture.blocked("The A9 fixture has no independent panel-position observation for sleep/wake edges.");
    }

    @Test
    @ru.voboost.voyemu.CoversAgent(value = "vehicle-display-auto-lift", partial = true)
    void preservesSelectionAndReportsAnUnconfirmedWrite() {
        throw EmulatorFixture.blocked("The A9 CAN fixture applies the setting and emits successful setting feedback. "
                + "This case needs an admitted one-shot missing or rejected SCREEN_AUTO_LIFT_CTRL feedback stimulus.");
    }
}

