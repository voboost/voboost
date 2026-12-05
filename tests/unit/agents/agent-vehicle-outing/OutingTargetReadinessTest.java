package ru.voboost.tests.installer.cli;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class OutingTargetReadinessTest {
    private static final String SETTINGS = "com.qinggan.app.vehiclesetting";
    private static final String POLICY = "com.qinggan.app.vehicle";

    @Test
    void stationaryEditorUsesTheVerifiedSettingsTarget() {
        assertTrue(InstallerDriver.OutingScope.SETTINGS.ready(Set.of(SETTINGS), true));
        assertTrue(InstallerDriver.OutingScope.SETTINGS.ready(Set.of(SETTINGS, POLICY), true));
        assertFalse(InstallerDriver.OutingScope.SETTINGS.ready(Set.of(POLICY), true));
    }

    @Test
    void speedCasesRequireBothAndroidTargets() {
        assertFalse(InstallerDriver.OutingScope.SPEED_POLICY.ready(Set.of(SETTINGS), true));
        assertTrue(InstallerDriver.OutingScope.SPEED_POLICY.ready(Set.of(SETTINGS, POLICY), true));
    }

    @Test
    void disabledAgentRequiresBothTargetsToBeInactive() {
        for (var scope : InstallerDriver.OutingScope.values()) {
            assertFalse(scope.ready(Set.of(SETTINGS), false));
            assertFalse(scope.ready(Set.of(POLICY), false));
            assertTrue(scope.ready(Set.of(), false));
        }
    }
}
