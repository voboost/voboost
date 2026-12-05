package ru.voboost.tests.installer.cli;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.voyemu.AdbProbeFixture;

class InstallerDeviceProbeHostTest {
    @Test void checksRealMacCliAgainstOwnedAdbInputs(@TempDir(cleanup = CleanupMode.ON_SUCCESS) Path work) throws Exception {
        String binary = System.getProperty("installerCli");
        if (binary == null) throw new IllegalArgumentException("absolute -PinstallerCli for the direct macOS executable is required");
        AdbProbeFixture.verify(Path.of(binary), work);
    }
}

