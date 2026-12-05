package ru.voboost.voyemu;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.RunFiles;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class StockOemWindowsTest {
    @Test void qualifiesStockAndroidWindowCoverage(EmulatorPreparation prepared) throws Exception {
        if (prepared == null || prepared.installer == null || !prepared.run.owns(prepared.session))
            throw EmulatorFixture.blocked("stock OEM window qualification requires the owned installer observation lane");
        Path machine = Path.of(EmulatorPreparation.field(prepared.run.identity(), "machine"));
        var before = StockOemWindows.identity(prepared.session, machine);
        Path beforeAbsence = prepared.installer.observeAbsentAndroidRoot(before.boot());
        var observation = StockOemWindows.observe(prepared.session, before);
        Path afterAbsence = prepared.installer.observeAbsentAndroidRoot(before.boot());
        if (!before.equals(StockOemWindows.identity(prepared.session, machine)))
            throw new IOException("stock OEM window qualification crossed its Android boot or endpoint");
        observation.addProperty("beforeAndroidRootAbsence", beforeAbsence.toString());
        observation.addProperty("afterAndroidRootAbsence", afterAbsence.toString());
        RunFiles.write(prepared.work.resolve("stock-oem-windows-" + UUID.randomUUID() + ".json"), observation);
    }
}
