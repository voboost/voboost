package ru.voboost.tests.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.installer.cli.InstallerDriver.LauncherRegressionSession;
import ru.voboost.voyemu.CoversAgent;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;
import ru.voboost.voyemu.LauncherPageSwipe;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.UiTarget;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentLauncher {
    @Test
    @CoversAgent("launcher")
    void retainsFixtureOrderAcrossReboot(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Launcher case");
        var fixture = Fixture.load();
        Path evidence = prepared.installer.verifyLauncherPersistence(prepared.catalog, fixture.apk(), fixture.metadata());
        assertEquals(new JsonPrimitive(true), RunFiles.read(evidence).get("semanticPersistenceVerified"),
                () -> "Launcher fixture order was not verified. Evidence: " + evidence);
        System.out.println("Launcher persistence evidence: " + evidence);
    }

    @Test
    @CoversAgent("launcher")
    void classifiesUserFixtureAndExcludesIneligiblePackages(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Launcher case");
        var fixture = Fixture.load();
        Path evidence = prepared.installer.verifyCatalogClassification(prepared.catalog, fixture.apk(), fixture.metadata());
        JsonObject proof = RunFiles.read(evidence);
        assertEquals("PASS", EmulatorPreparation.field(proof, "semanticFunctionalStatus"),
                () -> "Launcher catalog classification: " + proof.get("reason") + ". Evidence: " + evidence);
        System.out.println("Launcher catalog classification evidence: " + evidence);
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void appliesDisplayModesAndDensityToRunningUserApplication(EmulatorPreparation prepared) throws Exception {
        verify(prepared, (session, fixture) -> session.installer.verifyLauncherWindowPreferences(
                session.catalog, fixture.apk(), fixture.metadata()));
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void hidesAndRestoresUserAndOriginalApplications(EmulatorPreparation prepared) throws Exception {
        verify(prepared, (session, fixture) -> session.installer.verifyLauncherApplicationVisibility(
                session.catalog, fixture.apk(), fixture.metadata()));
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void stopsOwnedUserApplicationAndOffersNativeUninstall(EmulatorPreparation prepared) throws Exception {
        verify(prepared, (session, fixture) -> session.installer.verifyLauncherApplicationActions(
                session.catalog, fixture.apk(), fixture.metadata()));
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void keepsRunningAppLocaleInSyncAfterAdmittedRussianSwitch(EmulatorPreparation prepared) throws Exception {
        verify(prepared, (session, fixture) -> session.installer.verifyLauncherRussianLocale(
                session.catalog, fixture.apk(), fixture.metadata()));
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void preservesOemIconNamesOrderAndHitAreas(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Launcher case");
        Path directory = evidenceDirectory(prepared, "oem-layout");
        try (var launcher = prepared.installer.launcherRegressionSession(prepared.catalog)) {
            launcher.select(false);
            Sample stock = observeOpened(launcher, directory, "stock");
            launcher.select(true);
            Sample enabled = observeOpened(launcher, directory, "enabled");
            stock.scene().requireSameLayout(enabled.scene());
        }
        System.out.println("Stock and enabled Launcher geometry evidence: " + directory);
    }

    @Test
    @CoversAgent(value = "launcher", partial = true)
    void respondsToPageSwipesWithObservedRoundTrip(EmulatorPreparation prepared) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Launcher case");
        Path directory = evidenceDirectory(prepared, "page-swipes");
        try (var launcher = prepared.installer.launcherRegressionSession(prepared.catalog)) {
            launcher.select(false);
            Sample stockStart = observeOpened(launcher, directory, "stock");
            Sample stockNext = swipe(prepared, launcher, directory, "stock-next", stockStart, null, true);
            swipe(prepared, launcher, directory, "stock-prev", stockNext, stockStart, false);

            launcher.select(true);
            Sample enabledStart = observeOpened(launcher, directory, "enabled");
            stockStart.scene().requireSameLayout(enabledStart.scene());
            Sample enabledNext = swipe(prepared, launcher, directory, "enabled-next", enabledStart, stockNext, true);
            swipe(prepared, launcher, directory, "enabled-prev", enabledNext, enabledStart, false);
        }
        System.out.println("Stock and enabled Launcher swipe response evidence: " + directory);
    }

    private record Sample(JsonObject tree, LauncherRegression.Scene scene) {
        static Sample read(JsonObject tree) throws IOException { return new Sample(tree, LauncherRegression.scene(tree)); }
    }

    private static Path evidenceDirectory(EmulatorPreparation prepared, String test) throws IOException {
        return RunFiles.directory(prepared.work.resolve("launcher-" + test + "-" + UUID.randomUUID()));
    }

    private static Sample observeOpened(LauncherRegressionSession launcher, Path directory, String phase) throws Exception {
        JsonObject first = launcher.open();
        JsonObject second = launcher.observe(observationDeadline());
        RunFiles.write(directory.resolve(phase + "-opened.json"), first);
        RunFiles.write(directory.resolve(phase + "-confirmed.json"), second);
        var opened = Sample.read(first);
        var confirmed = Sample.read(second);
        confirmed.scene().requireFresh(opened.scene());
        opened.scene().requireSameLayout(confirmed.scene());
        launcher.requireCurrent();
        return confirmed;
    }

    private static Sample swipe(EmulatorPreparation prepared, LauncherRegressionSession launcher, Path directory,
            String phase, Sample origin, Sample expected, boolean next) throws Exception {
        launcher.requireCurrent();
        var before = Sample.read(launcher.observe(observationDeadline()));
        before.scene().requireFresh(origin.scene());
        origin.scene().requireSameLayout(before.scene());
        Path beforeFile = directory.resolve(phase + "-before.json");
        RunFiles.write(beforeFile, before.tree());

        var target = UiTarget.selectLauncherPage(before.tree(), before.scene().profile(), prepared.session.session());

        var input = new JsonObject();
        input.addProperty("phase", "launcher-page-response-" + phase);
        input.addProperty("next", next);
        try (var operation = prepared.run.reserve(ProductRun.Kind.CONFIGURE, input)) {
            operation.observePriorBoot(launcher.boot());
            operation.dispatch();
            long dispatchStart = System.nanoTime();
            JsonObject receipt;
            try {
                receipt = prepared.session.pageLauncher(target, next);
            } catch (OwnedSession.NotStarted unavailable) {
                operation.inputNotStarted(unavailable);
                throw EmulatorFixture.blocked("Launcher gesture rejected before input: " + unavailable.getMessage());
            }
            Path receiptFile = directory.resolve(phase + "-input.json");
            LauncherPageSwipe.finishInput(receipt, operation, beforeFile, receiptFile);

            long deadline = observationDeadline();
            Sample candidate = null;
            long firstObserved = 0;
            while (System.nanoTime() < deadline) {
                JsonObject tree = launcher.observe(deadline);
                long observedAt = System.nanoTime() - dispatchStart;
                Sample current;
                try {
                    current = Sample.read(tree);
                } catch (IOException transition) {
                    candidate = null;
                    continue;
                }
                current.scene().requireFresh(before.scene());
                if (!current.scene().disjointLabels(before.scene())) {
                    candidate = null;
                    continue;
                }
                if (candidate != null && current.scene().items().equals(candidate.scene().items())) {
                    var result = LauncherRegression.swipe(before.scene(), candidate.scene(), current.scene(),
                            firstObserved, observedAt);
                    Path afterFile = directory.resolve(phase + "-destination.json");
                    Path confirmedFile = directory.resolve(phase + "-confirmed.json");
                    RunFiles.write(afterFile, candidate.tree());
                    RunFiles.write(confirmedFile, current.tree());
                    var observedEffect = new JsonObject();
                    observedEffect.addProperty("dispatchToDestinationObservedNs", result.dispatchToDestinationObservedNs());
                    observedEffect.addProperty("dispatchToDestinationConfirmedNs", result.dispatchToDestinationConfirmedNs());
                    observedEffect.addProperty("timingBasis", "host gesture submission to post-gesture accessibility observations");
                    observedEffect.addProperty("frameCadenceObserved", false);
                    Path effectFile = directory.resolve(phase + "-effect.json");
                    RunFiles.write(effectFile, observedEffect);
                    launcher.requireCurrent();
                    if (expected != null) expected.scene().requireSameLayout(result.destination());
                    return current;
                }
                candidate = current;
                firstObserved = observedAt;
            }
            throw new IOException("Launcher did not show a stable distinct page after one swipe. Evidence: " + directory);
        }
    }

    private static long observationDeadline() { return System.nanoTime() + Duration.ofSeconds(20).toNanos(); }

    @FunctionalInterface private interface Run {
        Path execute(EmulatorPreparation prepared, Fixture fixture) throws Exception;
    }

    private static void verify(EmulatorPreparation prepared, Run recipe) throws Exception {
        assertNotNull(prepared, "Run emulatorStart before the Launcher case");
        try {
            Path evidence = recipe.execute(prepared, Fixture.load());
            assertTrue(RunFiles.read(evidence).get("verified").getAsBoolean());
            System.out.println("Launcher functional evidence: " + evidence);
        } catch (IOException unavailable) {
            if (unavailable.getMessage() != null && unavailable.getMessage().startsWith("BLOCKED:"))
                throw EmulatorFixture.blocked(unavailable.getMessage());
            throw unavailable;
        }
    }

    private record Fixture(Path apk, JsonObject metadata) {
        static Fixture load() throws IOException {
            String apk = System.getProperty("launcherFixture");
            if (apk == null || apk.isBlank()) throw new IOException("Built Launcher fixture is unavailable");
            var plan = RunFiles.read(Path.of("release", "beta1-functional-plan.json"));
            return new Fixture(Path.of(apk), plan.getAsJsonObject("fixture"));
        }
    }
}
