package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

// The rejection scenario can retain a failed operation, so it must run last in the agent lane.
@Order(Integer.MAX_VALUE)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@ExtendWith(EmulatorFixture.class)
@ru.voboost.voyemu.CoversAgent("settings")
class AgentSettingsSections {
    @Test
    void restoresMixedVehicleSelectionAfterClosingSection(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Agent Settings case");
        prepared.installer.verifyVehicleSectionRemembersAgentSelection(prepared.catalog);
    }

    @Test
    void keepsTheSavedChoicesAcrossRepeatedTogglesOfEverySection(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Agent Settings case");
        var evidence = prepared.installer.verifyAllSettingsSectionsRememberSelections(prepared.catalog);
        assertTrue(RunFiles.read(evidence).get("verified").getAsBoolean());
    }

    @Test
    void savesStartupFromPackagedCliWithoutReconfiguringRunningAgents(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the installer startup case");
        System.out.println("Installer startup mode evidence: " + prepared.installer.verifyInstallerStartupRoundTrip());
    }

    @Test
    void appliesSavedStartupModeOnColdBootAndRestoresOriginalMode(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the cold startup mode case");
        System.out.println("Cold startup mode evidence: " + prepared.installer.verifyInstallerStartupAfterColdBoot());
    }

    @Test
    void savesDeferredStartupModesAndRestoresOriginalIntent(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Agent Settings case");
        try {
            var evidence = prepared.installer.verifySettingsDeferredStartup();
            assertTrue(RunFiles.read(evidence).get("verified").getAsBoolean());
            System.out.println("Settings deferred startup evidence: " + evidence);
        } catch (IOException unavailable) {
            if (unavailable.getMessage() != null && unavailable.getMessage().startsWith("BLOCKED:"))
                throw EmulatorFixture.blocked(unavailable.getMessage());
            throw unavailable;
        }
    }

    @Test
    @Order(Integer.MAX_VALUE)
    void keepsTheSavedStartupModeWhenTheDeviceRejectsTheChange(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Settings rejection case");
        var evidence = prepared.installer.verifyStartupRejection(prepared.catalog);
        System.out.println("Settings startup rejection evidence: " + evidence);
        assertTrue(RunFiles.read(evidence).get("mutationFeedbackVerified").getAsBoolean(),
                () -> "Settings timeout notification appearance and disappearance were not observed. Evidence: " + evidence);
    }

    @Test
    @ru.voboost.voyemu.CoversAgent({"settings", "keyboard-en", "keyboard-ru"})
    void switchesBetweenConflictingKeyboardSelections(EmulatorPreparation prepared) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the Agent Settings case");
        try {
            var evidence = prepared.installer.verifySettingsKeyboardConflict(prepared.catalog);
            assertTrue(RunFiles.read(evidence).get("verified").getAsBoolean());
            System.out.println("Settings keyboard conflict evidence: " + evidence);
        } catch (IOException unavailable) {
            if (unavailable.getMessage() != null && unavailable.getMessage().startsWith("BLOCKED:"))
                throw EmulatorFixture.blocked(unavailable.getMessage());
            throw unavailable;
        }
    }
}
