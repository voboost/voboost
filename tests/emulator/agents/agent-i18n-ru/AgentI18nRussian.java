package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.voyemu.UiEvidence;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentI18nRussian {
    @Test
    @CoversAgent(value = "i18n-ru", partial = true)
    void showsRussianImmediatelyAfterEnglishOnA9(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Free A9 Language picker case");
        try {
            System.out.println("Free A9 Russian Language option evidence: "
                    + prepared.installer.verifyA9RussianLanguageOption(prepared.catalog));
        } catch (UiEvidence.Unavailable unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent(value = "i18n-ru", partial = true)
    void showsRussianAndTheEnglishFallbackInTheOemVehicleMenu(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Russian vehicle menu case");
        try {
            System.out.println("Russian vehicle menu evidence: " + prepared.installer.verifyRussianVehicleMenu(prepared.catalog));
        } catch (UiEvidence.Unavailable unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent(value = "i18n-ru", partial = true)
    void translatesDisconnectedBluetoothPhoneAndRestoresEnglish(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the BluetoothPhone localization case");
        System.out.println("BluetoothPhone localization evidence: "
                + prepared.installer.verifyRussianPhone(prepared.catalog));
    }

    @Test
    @CoversAgent(value = "i18n-ru", partial = true)
    void translatesNetworkWifiRescanAndRestoresEnglish(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Wi-Fi localization case");
        Path evidence = prepared.installer.verifyRussianWifiRescan(prepared.catalog);
        assertTrue(RunFiles.read(evidence).get("restored").getAsBoolean());
        System.out.println("Wi-Fi localization evidence: " + evidence);
    }

    @Test
    @CoversAgent(value = "i18n-ru", partial = true)
    void appliesAndRestoresRussianAcrossAndroidAndQnxRestart(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Russian localization case");
        Path evidence = prepared.installer.verifyI18nFunctional(prepared.catalog);
        System.out.println("Russian localization evidence: " + evidence);
        // Only a normally returned program may permit restoration. An uncertain operation stays fenced.
        var proof = RunFiles.read(evidence);
        if ("BLOCKED".equals(EmulatorPreparation.field(proof, "semanticFunctionalStatus")))
            throw EmulatorFixture.blocked("Russian localization: " + proof.get("reason") + ". Evidence: " + evidence);
        Path restoration = prepared.installer.finishI18nSuite(prepared.catalog);
        assertEquals("PASS", EmulatorPreparation.field(proof, "semanticFunctionalStatus"),
                () -> "Russian localization: " + proof.get("reason") + ". Evidence: " + evidence);
        assertEquals("restored", EmulatorPreparation.field(RunFiles.read(restoration), "status"),
                () -> "Original language and agent selection were not restored. Evidence: " + restoration);
        System.out.println("Russian localization restoration evidence: " + restoration);
    }
}
