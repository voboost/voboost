package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.MountSession;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.RunFiles;

class EmulatorPreparationTest {
    @TempDir Path directory;

    @Test void packagesAnExecutorWithoutASettingsStatusAlongsideReleaseAgents() throws Exception {
        Path app = directory.resolve("Voboost Installer.app");
        Path resources = Files.createDirectories(app.resolve("Contents/Resources"));
        Files.writeString(resources.resolve("agents.json"), """
                {"schemaVersion":2,"agents":[
                    {"id":"settings","status":"stable"},
                    {"id":"ui-qinggan","kind":"executor"}
                ]}
                """);
        var candidate = new EmulatorPreparation.Candidate(directory.resolve("release.dmg"),
                app, null, "manifest", "release", "catalog");

        assertEquals(List.of("settings", "ui-qinggan"), EmulatorPreparation.packagedAgents(candidate));
    }

    @Test void oneMachineSchedulesAgentsAndVerifiedCleanupBeforeInstaller() {
        Path machine = directory.resolve("machine");
        var configuration = new TestConfiguration(directory.resolve("voyemu"), machine, "profile", "fresh");
        var installer = new EmulatorPreparation.Lane("installer", "machine", configuration, false, true);
        var agents = new EmulatorPreparation.Lane("agents", "machine", configuration, true, true);
        assertEquals(java.util.List.of(
                new EmulatorPreparation.ScheduledLane(agents, EmulatorPreparation.StockPolicy.RESTORE_AFTER),
                new EmulatorPreparation.ScheduledLane(installer, EmulatorPreparation.StockPolicy.REQUIRE_ABSENT)),
                EmulatorPreparation.schedule(java.util.List.of(installer, agents)));
    }

    @Test void separateMachinesAndStandaloneRoleDoNotRemoveThePreparedAgentPackage() {
        var installer = new EmulatorPreparation.Lane("installer", "installer",
                new TestConfiguration(directory.resolve("voyemu"), directory.resolve("installer"), "profile", "fresh"),
                false, true);
        var agents = new EmulatorPreparation.Lane("agents", "agents",
                new TestConfiguration(directory.resolve("voyemu"), directory.resolve("agents"), "profile", "fresh"),
                true, true);
        assertEquals(java.util.List.of(
                new EmulatorPreparation.ScheduledLane(installer, EmulatorPreparation.StockPolicy.CONFIGURED),
                new EmulatorPreparation.ScheduledLane(agents, EmulatorPreparation.StockPolicy.CONFIGURED)),
                EmulatorPreparation.schedule(java.util.List.of(installer, agents)));
        assertEquals(java.util.List.of(new EmulatorPreparation.ScheduledLane(agents, EmulatorPreparation.StockPolicy.CONFIGURED)),
                EmulatorPreparation.schedule(java.util.List.of(agents)));
    }

    @Test void aRejectedUiTreeDoesNotPreventInfrastructureReadiness() throws Exception {
        OwnedSessionTest harness = new OwnedSessionTest();
        harness.directory = directory;
        var fixture = harness.new Fixture();
        fixture.rejectUiOnce = true;
        try (OwnedSession session = fixture.start()) {
            EmulatorPreparation.verifyInfrastructure(session, false);
            assertFalse(fixture.ops.contains("session.ui"));
            assertThrows(IOException.class, session::verifyAndroidUi);
        }
    }

    @Test void startsFromAColdAndroidBootWhenVoyemuRestoredACheckpoint() throws Exception {
        OwnedSessionTest harness = new OwnedSessionTest();
        harness.directory = directory;
        var fixture = harness.new Fixture();
        fixture.restored = true;
        fixture.expectedRebootMode = "cold";
        try (OwnedSession session = fixture.start()) {
            EmulatorPreparation.verifyInfrastructure(session, false);
            assertEquals(1, fixture.ops.stream().filter("multimedia.reboot"::equals).count());
            assertEquals(2, fixture.ops.stream().filter("session.wait"::equals).count());
            assertFalse(fixture.ops.contains("session.ui"));
        }
    }

    @Test void stoppedRunAllowsMountCleanupWithoutRestartOrSecondStop() throws Exception {
        OwnedSessionTest harness = new OwnedSessionTest();
        harness.directory = directory;
        OwnedSessionTest.Fixture fixture = harness.new Fixture();
        Path work = RunFiles.directory(directory.resolve("session-1"));
        JsonObject receipt = new JsonObject();
        receipt.addProperty("work", "session-1");
        receipt.addProperty("session", OwnedSessionTest.SESSION);
        try (ProductRun run = ProductRun.open(directory.resolve("leases"), fixture.machine, work)) {
            run.start(new VoyemuClient(fixture), "profile", false, false);
            assertFalse(EmulatorPreparation.stopped(fixture.machine, directory, receipt,
                    new VoyemuClient(fixture), "profile"));
        }
        assertTrue(EmulatorPreparation.stopped(fixture.machine, directory, receipt,
                new VoyemuClient(fixture), "profile"));
        JsonObject foreign = receipt.deepCopy();
        foreign.addProperty("session", "d".repeat(32));
        assertThrows(IOException.class, () -> EmulatorPreparation.stopped(fixture.machine,
                directory, foreign, new VoyemuClient(fixture), "profile"));
        assertEquals(1, fixture.ops.stream().filter("session.start"::equals).count());
        assertEquals(1, fixture.ops.stream().filter("session.stop"::equals).count());
    }

    @Test void detachFailureCanResumeWithAnAlreadyDetachedOtherCandidate() throws Exception {
        Path selected = directory.resolve("candidate.dmg");
        JsonObject receipt = new JsonObject();
        receipt.addProperty("file", selected.toString());
        receipt.addProperty("manifest", "manifest");
        receipt.addProperty("release", "release");
        receipt.addProperty("catalog", "catalog");
        receipt.addProperty("mountDevice", "original-device");
        AtomicInteger detachments = new AtomicInteger();
        class Backend implements MountSession.Backend {
            boolean mounted = true;
            boolean fail = true;
            public void attach() { throw new AssertionError("cleanup cannot attach"); }
            public boolean mounted() { return mounted; }
            public void detach() throws IOException {
                detachments.incrementAndGet();
                if (fail) throw new IOException("detach failed");
                mounted = false;
            }
            public void removeWork() {}
        }
        Backend backend = new Backend();
        Path work = directory.resolve("mount");
        var candidate = EmulatorPreparation.Candidate.cleanup(selected, receipt, work.resolve("app"),
                new MountSession(work, backend), "original-device");
        assertThrows(IOException.class, candidate::close);
        backend.fail = false;
        candidate = EmulatorPreparation.Candidate.cleanup(selected, receipt, work.resolve("app"),
                new MountSession(work, backend), "original-device");
        candidate.close();
        var detached = EmulatorPreparation.Candidate.cleanup(selected, receipt, work.resolve("app"),
                new MountSession(work, backend), null);
        detached.close();
        assertEquals(2, detachments.get());
        assertThrows(IOException.class, () -> EmulatorPreparation.Candidate.cleanup(selected,
                receipt, work.resolve("app"), new MountSession(work, backend), "foreign-device"));
        assertThrows(IOException.class, () -> EmulatorPreparation.Candidate.cleanup(directory.resolve("other.dmg"),
                receipt, work.resolve("app"), new MountSession(work, backend), null));
    }

    @Test void detachedCandidateCleanupDoesNotRequireTheApplicationOrReattach() throws Exception {
        Path selected = Files.createFile(directory.resolve("candidate.dmg"));
        Path work = RunFiles.directory(directory.resolve("candidate"));
        JsonObject receipt = new JsonObject();
        receipt.addProperty("file", selected.toString());
        receipt.addProperty("manifest", "manifest");
        receipt.addProperty("release", "release");
        receipt.addProperty("catalog", "catalog");
        receipt.addProperty("mountDevice", "detached-device");
        var candidate = EmulatorPreparation.Candidate.claimForCleanup(work, selected, receipt);
        assertFalse(Files.exists(candidate.app()));
        candidate.close();
        EmulatorPreparation.Candidate.claimForCleanup(work, selected, receipt).close();
        assertFalse(Files.exists(work.resolve("volume")));
        assertFalse(Files.exists(work.resolve("attach.log")));
        assertFalse(Files.exists(work.resolve("detach.log")));
    }
}
