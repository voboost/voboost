package ru.voboost.voyemu;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import ru.voboost.tests.EmulatorCheckReport.CaseCoverage;
import ru.voboost.tests.EmulatorCheckReport.Coverage;
import ru.voboost.tests.EmulatorCheckReport.Function;

/** Required observable behavior for a full emulator report. Empty cases and placeholder scenarios identify missing coverage. */
final class EmulatorCoverage {
    private static final String CLI = "ru.voboost.tests.installer.cli.InstallerCliLifecycleTest";
    private static final String GUI = "ru.voboost.tests.installer.gui.InstallerGuiLifecycleTest";
    private static final String AGENTS = "ru.voboost.tests.agents.";
    private static final String LIFECYCLE = "installsUninstallsReinstallsRebootsAndNormallyUninstalls";
    private static final String GUI_LIFECYCLE = "genuineGuiConnectsInstallsReopensCancelsAndUninstalls";

    private static List<Function> catalog() {
        List<Function> functions = new ArrayList<>();
        define(functions, null, "voyemu.owned-session", "ru.voboost.tests.installer.cli.SessionLifecycleTest",
                "ownsReadyAndroidAndStopsItsSession");
        define(functions, null, "installer-cli.clean-install-and-pair-cluster", CLI, LIFECYCLE);
        define(functions, null, "installer-cli.uninstall-and-verify-both-systems", CLI, LIFECYCLE);
        define(functions, null, "installer-cli.reinstall-and-uninstall-after-warm-reboot", CLI, LIFECYCLE);
        define(functions, null, "settings.uninstall-and-verify-both-systems", CLI,
                "uninstallsFromOemSettingsOnAnInstalledProduct");
        define(functions, null, "installer-cli.reapply-keeps-settings", CLI, "reappliesCurrentPackageAndPreservesSettings");
        define(functions, null, "installer-cli.reinstall-replaces-resource-application", CLI, "reinstallsOverPreviousResourceRelease");
        define(functions, null, "installer-cli.update-from-previous-release", CLI, "updatesFromPreviousRelease");
        define(functions, null, "installer-cli.update-preserves-changed-agent-selection", CLI,
                "updatesFromPreviousReleaseWithChangedAgentSelection");
        define(functions, null, "installer-cli.restore-keeps-settings", CLI, "restoresInstalledPackage");
        define(functions, null, "installer-cli.install-continues-after-client-exit", CLI, "installsClusterAfterInstallerDisconnects");
        define(functions, null, "installer-cli.uninstall-continues-after-client-exit", CLI, "reinstallsAfterInterruptedClusterRemoval");
        define(functions, null, "installer-cli.update-continues-after-client-exit", CLI, "updatesAcrossDisconnectedInstaller");
        define(functions, null, "installer-cli.reapply-continues-after-client-exit", CLI, "reappliesAcrossDisconnectedInstaller");
        define(functions, null, "installer-cli.recover-install-after-adb-loss", CLI, "installsAcrossAdbTransportLoss");
        define(functions, null, "installer-cli.recover-uninstall-after-adb-loss", CLI, "uninstallsAcrossAdbTransportLoss");
        define(functions, null, "installer-cli.recover-update-after-adb-loss", CLI, "updatesAcrossAdbTransportLoss");
        placeholder(functions, null, "installer-cli.rollback-mixed-update", CLI, "rollsBackFailedMixedUpdate",
                "A verified predecessor, mixed APK/native update packages and a bounded post-admission activation "
                        + "failure are required to prove recovery of the prior signed APK, system files and saved settings.");
        define(functions, null, "installer-cli.repeated-status-and-observation", CLI, "exportsVerifiedLogsFromInstalledProduct");
        define(functions, null, "installer-cli.export-logs", CLI, "exportsVerifiedLogsFromInstalledProduct");
        define(functions, null, "installer-gui.connect-install-reopen", GUI, GUI_LIFECYCLE);
        define(functions, null, "installer-gui.cancel-and-confirm-uninstall", GUI, GUI_LIFECYCLE);
        define(functions, null, "installer-gui.explicit-device-selection", GUI, GUI_LIFECYCLE);
        define(functions, null, "installer-gui.save-deferred-startup-mode", GUI, GUI_LIFECYCLE);
        define(functions, null, "installer-gui.restore", GUI, GUI_LIFECYCLE);
        placeholder(functions, null, "installer-gui.export-logs-and-cancel-folder-picker", GUI,
                "exportsLogsAndCancelsNativeFolderPicker",
                "An AX observer that proves ownership of the native folder picker and selects a fresh run-owned "
                        + "directory is required. The CLI log archive exercises its separate export route.");
        define(functions, null, "installer-gui.recover-adb-disconnect-before-install", GUI,
                "reconnectsAfterAdbTransportLossBeforeMutation");
        define(functions, null, "installer-gui.recover-adb-disconnect-after-admission", GUI,
                "reconcilesMutationAfterAdbTransportLoss");
        placeholder(functions, null, "installer-gui.reinstall-degraded-product", GUI,
                "reinstallsCompatibleDegradedProduct",
                "An authentic signed installed fixture with known compatible identity, recoverable degraded health "
                        + "and GUI reinstall enabled is required.");
        placeholder(functions, null, "installer-gui.no-device-unauthorized-and-unsupported", GUI,
                "presentsNoDeviceUnauthorizedAndUnsupportedStates",
                "Isolated device discovery fixtures are required for a truly absent transport, an unauthorized ADB "
                        + "transport and an identified but unsupported target.");
        placeholder(functions, null, "installer-gui.controls-and-appearance", GUI,
                "observesSharedControlsDuringOperationAndAcrossAppearanceVariants",
                "Reviewed native AX routes and visuals are required for English/Russian, light/dark, both supported "
                        + "window sizes and log access during a live operation.");

        agent(functions, "cluster-theme-minimalist", "raised-layout-and-rollback", "AgentClusterThemeMinimalist",
                "replacesAndRestoresTheRaisedClusterLayout");
        agent(functions, "vehicle-drive-pedestrian-warning", "vehicle-settings", "AgentPedestrianWarning",
                "hidesOffIconFromVehicleSettings");
        agent(functions, "vehicle-drive-pedestrian-warning", "drawer", "AgentPedestrianWarning",
                "hidesOffIconFromDrawer");
        agent(functions, "vehicle-drive-pedestrian-warning", "cold-boot-icons", "AgentPedestrianWarning",
                "keepsOffIconHiddenAfterColdRestart", "hidesAndRestoresOffIconAfterColdRestart");
        agent(functions, "vehicle-drive-pedestrian-warning", "sound-and-icons-across-restarts", "AgentPedestrianWarning",
                "keepsSoundDisabledAfterColdRestart", "keepsSoundDisabledAndIconsUnchangedAfterMultimediaRestart");
        agent(functions, "vehicle-drive-forced-ev", "vehicle-settings-on-and-off", "AgentForcedEv",
                "preservesExplicitVehicleSettingsOnAndOff");
        agent(functions, "vehicle-drive-forced-ev", "save-to-electric-initial-command", "AgentForcedEv",
                "returnsDirectlyToForcedEvFromSave");
        agent(functions, "vehicle-drive-forced-ev", "retained-selection-and-explicit-off", "AgentForcedEv",
                "preservesSelectionAndKeepsExplicitOffAcrossRestarts");
        agent(functions, "vehicle-drive-forced-ev", "cold-start-within-five-seconds", "AgentForcedEv",
                "restoresWithPedestrianWarningWithinFiveSeconds");
        agent(functions, "vehicle-drive-pedestrian-warning", "cold-start-within-five-seconds", "AgentForcedEv",
                "restoresWithPedestrianWarningWithinFiveSeconds");
        agent(functions, "vehicle-drive-outing", "speed-threshold-and-three-policies", "AgentVehicleOuting",
                "appliesThreePoliciesAtTheStockSpeedThreshold");
        agent(functions, "vehicle-drive-outing", "edit-cancel-and-restore-policy", "AgentVehicleOuting",
                "editsAndRestoresTheOemPolicyWithoutCrossingTheSpeedThreshold");
        agent(functions, "vehicle-drive-outing", "settings-row-copies-individual-and-restores-oem", "AgentVehicleOuting",
                "usesIndividualSettingsButtonAndHintAndRestoresStockOuting");
        agent(functions, "vehicle-drive-outing", "sampled-previous-mode-toast", "AgentVehicleOuting",
                "readsPreviousModeToastAfterIndependentCanReadback");
        agent(functions, "vehicle-drive-outing", "first-toast-presentation-after-mode-transition", "AgentVehicleOuting");

        agent(functions, "settings", "restore-group-checkbox-selection", "AgentSettingsSections",
                "restoresMixedVehicleSelectionAfterClosingSection");
        agent(functions, "settings", "deferred-startup-mode", "AgentSettingsSections",
                "savesDeferredStartupModesAndRestoresOriginalIntent");
        agent(functions, "settings", "all-sections-and-repeated-checkbox-input", "AgentSettingsSections",
                "keepsTheSavedChoicesAcrossRepeatedTogglesOfEverySection");
        agent(functions, "settings", "deferred-startup-from-packaged-cli", "AgentSettingsSections",
                "savesStartupFromPackagedCliWithoutReconfiguringRunningAgents");
        agent(functions, "settings", "saved-startup-applied-on-cold-boot", "AgentSettingsSections",
                "appliesSavedStartupModeOnColdBootAndRestoresOriginalMode");
        agent(functions, "settings", "rejected-startup-change-keeps-saved-mode", "AgentSettingsSections",
                "keepsTheSavedStartupModeWhenTheDeviceRejectsTheChange");
        agent(functions, "settings", "mutation-progress-and-error", "AgentSettingsSections");
        agent(functions, "settings-engineering-menu", "both-stock-entrypoints-and-rollback", "AgentSettingsEngineeringMenu",
                "opensBothStockMenusOnlyWhenEnabled");
        agent(functions, "ui-qinggan", "native-dialog-actions", "AgentUiQinggan",
                "cancelsOemUninstallDialogWithoutChangingProductState");
        agent(functions, "ui-qinggan", "oem-control-geometry-themes-and-interaction", "AgentUiQinggan");
        agent(functions, "login-activation-skip", "legitimate-activation-and-startup", "AgentLoginActivationSkip");

        agent(functions, "keyboard-en", "english-text-and-native-rollback", "AgentKeyboard", "englishOnlyCommitsLatinText");
        agent(functions, "keyboard-ru", "switch-layout-and-preserve-text", "AgentKeyboard", "russianAndEnglishSwitchAndPreserveText");
        agent(functions, "keyboard-ru", "mutual-exclusion", "AgentSettingsSections",
                "switchesBetweenConflictingKeyboardSelections");
        agent(functions, "keyboard-en", "mutual-exclusion", "AgentSettingsSections",
                "switchesBetweenConflictingKeyboardSelections");
        agent(functions, "font-cyrillic", "navi-visible-cyrillic", "AgentFontCyrillic", "changesTheNaviMoscowRasterOnlyWhenEnabled");
        agent(functions, "font-cyrillic", "phone-and-cluster-cyrillic", "AgentFontCyrillic",
                "rendersCompactCyrillicCallerNameInAndroidAndQnx");
        agent(functions, "i18n-en", "english-resources-and-locale-coexistence", "AgentI18nEnglish",
                "showsTheOemOutdoorAirQualityInTheSelectedLanguage");
        agent(functions, "i18n-ru", "a9-russian-option-immediately-after-english", "AgentI18nRussian",
                "showsRussianImmediatelyAfterEnglishOnA9");
        agent(functions, "i18n-ru", "android-and-cluster-select-restart-and-restore", "AgentI18nRussian",
                "appliesAndRestoresRussianAcrossAndroidAndQnxRestart");
        agent(functions, "i18n-ru", "visible-vehicle-setting-russian-and-english-fallback", "AgentI18nRussian",
                "showsRussianAndTheEnglishFallbackInTheOemVehicleMenu");
        agent(functions, "i18n-ru", "visible-phone-captions-and-english-rollback", "AgentI18nRussian",
                "translatesDisconnectedBluetoothPhoneAndRestoresEnglish");
        agent(functions, "i18n-ru", "visible-systemui-caption-and-english-rollback", "AgentI18nEnglish",
                "showsTheOemOutdoorAirQualityInTheSelectedLanguage");
        agent(functions, "i18n-ru", "visible-wifi-rescan-and-english-rollback", "AgentI18nRussian",
                "translatesNetworkWifiRescanAndRestoresEnglish");
        agent(functions, "i18n-ru", "visible-resources-and-fallback-in-other-oem-apps", "AgentI18nRussian");

        agent(functions, "launcher", "eligible-user-and-original-applications", "AgentLauncher",
                "classifiesUserFixtureAndExcludesIneligiblePackages");
        agent(functions, "launcher", "drag-order-survives-reboot", "AgentLauncher", "retainsFixtureOrderAcrossReboot");
        agent(functions, "launcher", "window-fitting-and-live-density", "AgentLauncher",
                "appliesDisplayModesAndDensityToRunningUserApplication");
        agent(functions, "launcher", "user-and-original-applications-enable-disable", "AgentLauncher",
                "hidesAndRestoresUserAndOriginalApplications");
        agent(functions, "launcher", "stop-and-uninstall-user-application", "AgentLauncher",
                "stopsOwnedUserApplicationAndOffersNativeUninstall");
        agent(functions, "launcher", "running-application-locale", "AgentLauncher",
                "keepsRunningAppLocaleInSyncAfterAdmittedRussianSwitch");
        agent(functions, "launcher", "oem-icon-layout", "AgentLauncher",
                "preservesOemIconNamesOrderAndHitAreas");
        agent(functions, "launcher", "observed-page-swipe-round-trip", "AgentLauncher",
                "respondsToPageSwipesWithObservedRoundTrip");
        agent(functions, "launcher", "page-swipe-frame-cadence", "AgentLauncher");

        agent(functions, "media-apps", "filter-and-restore-launcher-sources", "AgentMediaApps",
                "filtersAndRestoresOemLauncherSources");
        agent(functions, "media-apps", "launcher-catalog-launch-and-removal", "AgentMediaApps",
                "projectsLaunchesAndRemovesFixtureInOemLauncher");
        agentPlaceholder(functions, "media-apps", "activate-and-remove-source-in-launcher-and-media", "AgentMediaApps",
                "projectsThirdPartyAppsAndClearsRemovedSelectionInBothOemSurfaces",
                "The independently observed OEM QGMedia source window and a shared-source read before and after "
                        + "removing the selected fixture are required.");
        agent(functions, "media-popup-external-apps", "island-track-text-and-playback-end",
                "AgentMediaPopupExternalApps", "showsExternalTrackTextAndClearsItAfterPlaybackEnds");
        agentPlaceholder(functions, "media-popup-external-apps", "island-track-artwork-timeout-and-priority",
                "AgentMediaPopupExternalApps", "showsAndDismissesExternalTrackInStockIsland",
                "A screenshot tied to the OEM artwork bounds and popup epoch, the stock placeholder, automatic hide "
                        + "timing, same-track reattach prevention and observed stock takeover are required.");
        agentPlaceholder(functions, "steering-media-app-switcher", "cycle-media-application-and-oem-passthrough",
                "AgentSteeringMediaAppSwitcher", "cyclesThirdPartyAppsAndRestoresStockSourceAction",
                "Owned Alpha and Bravo fixture admission, both foreground app observations and the stock QGMedia SRC "
                        + "window are required, with a proven wheel dispatch route into the stock key translator.");
        agentPlaceholder(functions, "steering-media-session", "transport-controls-and-call-passthrough",
                "AgentSteeringMediaSession", "dispatchesTransportAndPreservesStockDuringCalls",
                "The fixture's actual Android transport callbacks and a same-boot stock terminal observation with "
                        + "the agent disabled and an active OEM call are required.");

        agent(functions, "phone", "phonebook-import-and-rollback", "AgentPhone", "preservesTheImportedPlusOnlyWhenEnabled");
        agent(functions, "phone", "outgoing-plus-seven-and-reconnect", "AgentPhone",
                "reconnectsAndDialsTheImportedPlusSevenNumber");
        agent(functions, "phone", "incoming-name-on-android-and-cluster", "AgentPhone",
                "showsTheIncomingCyrillicCallerInAndroidAndQnx");
        agentPlaceholder(functions, "phone", "structured-vcard-import", "AgentPhone",
                "importsStructuredVcardNamesThroughTheOemProducer",
                "The Free A9 synthetic PBAP adapter needs to deliver a structured vCard through the OEM parser "
                        + "instead of a preformatted name.");
        agentPlaceholder(functions, "phone", "oem-date-fallback", "AgentPhone",
                "rendersTheOemDateFallbackForAnUnknownLocale",
                "The synthetic contact fixture needs controlled call-log timestamps and reference dates, "
                        + "and the date fallback needs OEM date-rendering evidence.");
        agent(functions, "vehicle-display-auto-lift", "oem-row-and-can-readback", "AgentVehicleDisplayAutoLift",
                "showsTheCanValueInTheOemRowAndHidesTheRowWhenDisabled");
        agent(functions, "vehicle-display-auto-lift", "toggle-and-display-power", "AgentVehicleDisplayAutoLift",
                "changesTheOemSettingAndRetainsItAcrossDisplayOffAndOn");
        agentPlaceholder(functions, "vehicle-display-auto-lift", "cold-persistence", "AgentVehicleDisplayAutoLift",
                "restoresTheSettingAfterColdBoot",
                "The A9 CAN fixture's PEPS persistence allowlist omits SCREEN_AUTO_LIFT_CTRL.");
        agentPlaceholder(functions, "vehicle-display-auto-lift", "panel-movement", "AgentVehicleDisplayAutoLift",
                "movesThePanelOnPowerEdges",
                "The A9 fixture has no independent panel-position observation for sleep/wake edges.");
        agentPlaceholder(functions, "vehicle-display-auto-lift", "unconfirmed-write", "AgentVehicleDisplayAutoLift",
                "preservesSelectionAndReportsAnUnconfirmedWrite",
                "An admitted one-shot missing or rejected SCREEN_AUTO_LIFT_CTRL feedback stimulus is required.");
        agentPlaceholder(functions, "vehicle-restore-drive", "save-guest-mode-and-send-first-cold-start-packet",
                "AgentVehicleRestoreDrive", "restoresTheFirstGuestDrivePacketAfterColdStart",
                "An independently confirmed OEM guest, the OEM pre-transition PEPS path with previous ACC visible, "
                        + "fresh DRIVING_MODE_SET_FB and a way to preserve and restore the daemon's guest-mode record "
                        + "are required.");
        agent(functions, "vehicle-restore-seats", "guest-slot-and-login-panel-rollback", "AgentVehicleRestoreSeats",
                "exposesOnlyDrivingSlotAndRestoresTheLoginPanelWhenDisabled");
        agentPlaceholder(functions, "vehicle-restore-seats", "save-and-restore-seats-and-mirrors", "AgentVehicleRestoreSeats",
                "savesAndRestoresGuestSeatAndMirrorPosition",
                "A confirmed OEM guest with DSMemory=1, closed seat and mirror controller input, DMS_SET_MEMORY_FB, "
                        + "eight sampled axes and an observed OEM controller recall after a full cold start are required.");

        return List.copyOf(functions);
    }

    static void validateKnownCases(List<String> discovered, List<Function> required) throws IOException {
        Set<String> known = Set.copyOf(discovered);
        for (Function function : required) {
            for (String test : function.cases()) {
                if (!known.contains(test)) {
                    throw new IOException("Unknown E2E case for " + function.id() + ": " + test);
                }
            }
        }
    }

    static List<Function> required(List<String> packagedAgents) {
        List<Function> functions = new ArrayList<>(catalog());
        Set<String> packaged = Set.copyOf(packagedAgents);
        for (String agent : packagedAgents) {
            if (functions.stream().noneMatch(function -> agent.equals(function.agent()))) {
                define(functions, agent, "agent-" + agent + ".runtime", AGENTS);
            }
        }
        return functions.stream()
                .filter(function -> function.agent() == null || packaged.contains(function.agent())).toList();
    }

    private static void agent(List<Function> functions, String owner, String feature, String type, String... methods) {
        define(functions, owner, "agent-" + owner + "." + feature, AGENTS + type, methods);
    }

    private static void define(List<Function> functions, String owner, String id, String type, String... methods) {
        functions.add(new Function(id, owner, Arrays.stream(methods)
                .map(method -> new CaseCoverage(type + "." + method, Coverage.COMPLETE)).toList()));
    }

    private static void agentPlaceholder(List<Function> functions, String owner, String feature, String type,
            String method, String reason) {
        placeholder(functions, owner, "agent-" + owner + "." + feature, AGENTS + type, method, reason);
    }

    /** A scenario that only records what it still needs stays an open gap in every report, whatever its outcome. */
    private static void placeholder(List<Function> functions, String owner, String id, String type, String method,
            String reason) {
        functions.add(new Function(id, owner,
                List.of(new CaseCoverage(type + "." + method, Coverage.PLACEHOLDER, reason))));
    }

    private EmulatorCoverage() {}
}
