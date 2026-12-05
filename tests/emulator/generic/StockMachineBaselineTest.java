package ru.voboost.voyemu;

import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class StockMachineBaselineTest {
    @Test void observesAbsenceInBothOwnedGuests(EmulatorPreparation prepared) throws Exception {
        if (prepared == null || prepared.installer == null || !prepared.run.owns(prepared.session))
            throw EmulatorFixture.blocked("stock baseline requires an owned Android and QNX session");
        String publicRoot = System.getProperty("productPublicRoot");
        if (publicRoot == null || !Path.of(publicRoot).isAbsolute())
            throw EmulatorFixture.blocked("provide the absolute productPublicRoot used for the candidate");
        Path evidence = prepared.installer.verifyStockMachineBaseline(Path.of(publicRoot));
        System.out.println("Stock Android and QNX evidence: " + evidence);
    }
}

