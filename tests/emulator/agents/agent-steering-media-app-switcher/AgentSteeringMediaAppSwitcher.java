package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentSteeringMediaAppSwitcher {
    @Test
    @CoversAgent("steering-media-app-switcher")
    void cyclesThirdPartyAppsAndRestoresStockSourceAction(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the steering app switcher case");
        MediaCasePreflight.blockForMissingWheel(prepared, "steering-media-app-switcher", Map.of("custom", 3090),
                "Requires owned Alpha and Bravo fixture admission, both foreground app observations, "
                        + "and the stock QGMedia SRC window for pass-through.");
    }
}
