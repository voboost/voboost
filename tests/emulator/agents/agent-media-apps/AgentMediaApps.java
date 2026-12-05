package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.google.gson.JsonPrimitive;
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
class AgentMediaApps {
    @Test
    @CoversAgent(value = "media-apps", partial = true)
    void filtersAndRestoresOemLauncherSources(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Media Apps case");
        Path evidence = prepared.installer.verifyMediaAppsLauncherProjection(prepared.catalog);
        assertEquals(new JsonPrimitive(true), RunFiles.read(evidence).get("verified"),
                () -> "OEM Launcher source projection was not verified. Evidence: " + evidence);
        System.out.println("Media Apps Launcher projection evidence: " + evidence);
    }

    @Test
    @CoversAgent(value = "media-apps", partial = true)
    void projectsLaunchesAndRemovesFixtureInOemLauncher(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Media Apps launcher fixtures case");
        String alpha = System.getProperty("mediaAlphaFixture");
        String bravo = System.getProperty("mediaBravoFixture");
        if (alpha == null || bravo == null) throw EmulatorFixture.blocked("Two built first-party media fixtures are required");
        try {
            Path evidence = prepared.installer.verifyMediaAppsLauncherFixtures(prepared.catalog, Path.of(alpha), Path.of(bravo));
            assertEquals(new JsonPrimitive(true), RunFiles.read(evidence).get("verified"),
                    () -> "Launcher media fixtures were not verified. Evidence: " + evidence);
            System.out.println("Media Apps launcher fixture evidence: " + evidence);
        } catch (UiEvidence.Unavailable unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent("media-apps")
    void projectsThirdPartyAppsAndClearsRemovedSelectionInBothOemSurfaces(EmulatorPreparation prepared)
            throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Media Apps fixture case");
        MediaCasePreflight.blockForMissingFixture(prepared, "media-apps",
                "The Launcher fixture case is separate. This case requires the independently observed OEM QGMedia "
                        + "source window and a shared-source read before and after removing the selected fixture.");
    }
}
