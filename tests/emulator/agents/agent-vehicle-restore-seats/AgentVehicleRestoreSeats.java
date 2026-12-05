package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.UiEvidence;

@ExtendWith(EmulatorFixture.class)
class AgentVehicleRestoreSeats {
    @Test
    @CoversAgent(value = "vehicle-restore-seats", partial = true)
    void exposesOnlyDrivingSlotAndRestoresTheLoginPanelWhenDisabled(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the guest seat-memory panel case");
        try {
            System.out.println("Guest seat-memory panel evidence: " + prepared.installer.verifyGuestSeatPanel(prepared.catalog));
        } catch (OwnedSession.NotStarted unavailable) {
            if (!unavailable.inputCoverageUnavailable() || unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked("The owned OEM seat-memory control has no current Voyemu input coverage");
        } catch (UiEvidence.Unavailable unavailable) {
            if (unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent("vehicle-restore-seats")
    void savesAndRestoresGuestSeatAndMirrorPosition(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the guest seat-memory persistence case");
        throw EmulatorFixture.blocked("Guest seat-memory persistence requires a confirmed OEM guest and DSMemory=1, "
                + "closed seat and mirror controller input for a disposable slot, DMS_SET_MEMORY_FB, "
                + "eight independently sampled axes, and observation of the OEM controller recall after full cold start. "
                + "The seat-memory UI alone cannot demonstrate this behavior.");
    }
}
