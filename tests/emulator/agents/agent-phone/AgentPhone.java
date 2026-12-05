package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.tests.installer.cli.InstallerDriver;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentPhone {
    @Test
    @CoversAgent(value = "phone", partial = true)
    void preservesTheImportedPlusOnlyWhenEnabled(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Phone contact import case");
        System.out.println("Phone contact import evidence: " + prepared.installer.verifyPhoneContactImport(prepared.catalog));
    }

    @Test
    @CoversAgent(value = "phone", partial = true)
    void showsTheIncomingCyrillicCallerInAndroidAndQnx(EmulatorPreparation prepared) throws Exception {
        verifyCall(prepared, true);
    }

    @Test
    @CoversAgent(value = "phone", partial = true)
    void reconnectsAndDialsTheImportedPlusSevenNumber(EmulatorPreparation prepared) throws Exception {
        verifyCall(prepared, false);
    }

    @Test
    @CoversAgent(value = "phone", partial = true)
    void importsStructuredVcardNamesThroughTheOemProducer() {
        throw EmulatorFixture.blocked("The Free A9 synthetic PBAP adapter creates BTContactItem from a "
                + "preformatted name. The fixture needs to deliver a structured vCard through the OEM parser.");
    }

    @Test
    @CoversAgent(value = "phone", partial = true)
    void rendersTheOemDateFallbackForAnUnknownLocale() {
        throw EmulatorFixture.blocked("The synthetic contact fixture does not accept controlled call-log timestamps "
                + "and reference dates. The date fallback needs a distinct input and OEM date-rendering evidence.");
    }

    private static void verifyCall(EmulatorPreparation prepared, boolean incoming) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Phone call case");
        try {
            System.out.println("Phone call evidence: " + prepared.installer.verifyPhoneCall(prepared.catalog, incoming));
        } catch (InstallerDriver.PhoneBlocked unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }
}

