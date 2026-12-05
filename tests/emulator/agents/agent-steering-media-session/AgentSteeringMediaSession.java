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
class AgentSteeringMediaSession {
    @Test
    @CoversAgent("steering-media-session")
    void dispatchesTransportAndPreservesStockDuringCalls(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the steering media session case");
        MediaCasePreflight.blockForMissingWheel(prepared, "steering-media-session",
                Map.of("next", 3, "previous", 4, "ok", 6),
                "Requires the fixture's actual Android transport callbacks and a same-boot "
                        + "stock terminal observation with the agent disabled and an active OEM call.");
    }
}
