package ru.voboost.tests.retirement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.MachineLease;
import ru.voboost.voyemu.OwnedSession;
import ru.voboost.voyemu.TestConfiguration;
import ru.voboost.voyemu.VoyemuClient;

/** Explicit registration of a prior stop or a replaced disposable fixture. */
class FailedFixtureRetirementTest {
    private static Path input(String name) throws IOException {
        String value = System.getProperty(name);
        if (value == null || !Path.of(value).isAbsolute()) {
            throw new IOException("absolute " + name + " required");
        }
        return Path.of(value);
    }

    @Test
    void importsOnlyTheExistingCorrelatedStopAndRequiresANewBaseline() throws Exception {
        if (!"true".equals(System.getProperty("retireStoppedFailure"))) {
            throw new IOException("explicit retireFailedFixture entry required");
        }
        TestConfiguration config = TestConfiguration.fromSystemProperties();
        if (!"resume".equals(config.scenario())) {
            throw new IOException("retirement registration requires scenario=resume");
        }
        Path work = input("resumeRun").toRealPath();
        try (ProductRun run = ProductRun.resumeForRetirement(MachineLease.configuredRoot(),
                config.machine(), work)) {
            Path proof;
            if (Boolean.getBoolean("rebuiltFixture")) {
                proof = run.retireRebuiltFixture();
            } else {
                Path api = RunFiles.directory(work.resolve("retirement-api-" + UUID.randomUUID()));
                VoyemuClient client = VoyemuClient.process(config.voyemu(), api);
                String operatorStop = System.getProperty("operatorStopRequest");
                if (operatorStop != null) {
                    proof = run.importInterruptedPreparationStop(
                            OwnedSession.verifyOperatorStop(client, config.profile(), config.machine(),
                                    work.resolve("session"), operatorStop));
                } else {
                    OwnedSession stopped = run.isStoppedStartupRejection()
                        ? OwnedSession.verifyStoppedForRetirement(client, config.profile(), config.machine(),
                                work.resolve("session"))
                        : OwnedSession.resume(client, config.profile(), config.machine(), work.resolve("session"));
                    proof = run.importExistingStop(stopped);
                }
            }
            if (!Files.isRegularFile(proof)) throw new IOException("retirement was not persisted");
        }
    }
}
