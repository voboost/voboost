package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@ExtendWith(EmulatorFixture.class)
class AgentVehicleRestoreDrive {
    @Test
    @CoversAgent("vehicle-restore-drive")
    void restoresTheFirstGuestDrivePacketAfterColdStart(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the guest drive-mode case");
        var history = prepared.session.readDriveModeHistory();
        if (!history.has("status") || !history.get("status").isJsonPrimitive()
                || !"observed".equals(history.get("status").getAsString()))
            throw EmulatorFixture.blocked("Guest drive requires current vehicle.mode.history from the owned Android CAN service");
        throw EmulatorFixture.blocked("Guest drive test requires an independently confirmed OEM guest, the OEM pre-transition "
                + "onBCM_PEPSChangeData(int[], boolean) path with previous ACC visible, fresh DRIVING_MODE_SET_FB, "
                + "and a way to preserve and restore the daemon's existing guest-mode record. "
                + "The CAN command journal alone cannot establish those preconditions.");
    }
}
