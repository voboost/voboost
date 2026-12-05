package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.voyemu.UiEvidence;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentI18nEnglish {
    @Test
    @CoversAgent(value = {"i18n-en", "i18n-ru"}, partial = true)
    void showsTheOemOutdoorAirQualityInTheSelectedLanguage(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the English localization case");
        try {
            System.out.println("English OEM caption evidence: " + prepared.installer.verifyEnglishAirQuality(prepared.catalog));
        } catch (UiEvidence.Unavailable unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }
}
