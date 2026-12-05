package ru.voboost.tests.agents;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@ExtendWith(EmulatorFixture.class)
@CoversAgent("cluster-theme-minimalist")
class AgentClusterThemeMinimalist {
    @Test
    void replacesAndRestoresTheRaisedClusterLayout(EmulatorPreparation prepared) throws Exception {
        prepared.installer.verifyMinimalistRollback(prepared.catalog);
    }
}
