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
class AgentMediaPopupExternalApps {
    @Test
    @CoversAgent(value = "media-popup-external-apps", partial = true)
    void showsExternalTrackTextAndClearsItAfterPlaybackEnds(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the external media popup case");
        String alpha = System.getProperty("mediaAlphaFixture");
        if (alpha == null) throw EmulatorFixture.blocked("The owned Alpha media fixture build is required");
        try {
            Path evidence = prepared.installer.verifyMediaPopupPlayback(prepared.catalog, Path.of(alpha));
            assertEquals(new JsonPrimitive(true), RunFiles.read(evidence).get("verified"),
                    () -> "Island playback observations incomplete. Evidence: " + evidence);
            System.out.println("Island external playback evidence: " + evidence);
        } catch (UiEvidence.Unavailable unavailable) {
            throw EmulatorFixture.blocked(unavailable.getMessage());
        }
    }

    @Test
    @CoversAgent("media-popup-external-apps")
    void showsAndDismissesExternalTrackInStockIsland(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the external media popup case");
        throw EmulatorFixture.blocked("Full Island coverage needs a screenshot tied to the OEM artwork bounds and "
                + "current popup epoch, the stock placeholder, automatic hide timing, same-track reattach prevention "
                + "and observed stock takeover. The Play → End metadata cycle is a separate partial case.");
    }
}
