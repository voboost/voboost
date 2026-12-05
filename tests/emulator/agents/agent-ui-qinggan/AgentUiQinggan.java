package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@ExtendWith(EmulatorFixture.class)
@CoversAgent(value = "ui-qinggan", partial = true)
class AgentUiQinggan {
    @Test
    void cancelsOemUninstallDialogWithoutChangingProductState(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Qinggan UI case");
        var evidence = prepared.installer.verifyQingganRemovalDialog(prepared.catalog);
        assertTrue(RunFiles.read(evidence).get("cancelVerified").getAsBoolean());
        System.out.println("Qinggan OEM confirmation evidence: " + evidence);
    }
}
