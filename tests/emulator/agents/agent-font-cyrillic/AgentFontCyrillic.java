package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.installer.cli.InstallerDriver;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.voyemu.UiEvidence;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentFontCyrillic {
    @Test
    @CoversAgent(value = "font-cyrillic", partial = true)
    void changesTheNaviMoscowRasterOnlyWhenEnabled(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Cyrillic font case");
        try {
            System.out.println("Navi Cyrillic raster evidence: " + prepared.installer.verifyNaviFont(prepared.catalog));
        } catch (UiEvidence.Unavailable unavailable) {
            if (unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent(value = "font-cyrillic", partial = true)
    void rendersCompactCyrillicCallerNameInAndroidAndQnx(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Cyrillic caller spacing case");
        try {
            prepared.installer.verifyCyrillicCallerSpacing(prepared.catalog);
        } catch (InstallerDriver.PhoneBlocked unavailable) {
            if (unavailable.getSuppressed().length != 0) throw unavailable;
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }
}
