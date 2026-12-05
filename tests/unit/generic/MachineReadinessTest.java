package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.voboost.tests.RunFiles;

/** Behavioural host tests for the early machine-readiness guard; no VM is touched. */
class MachineReadinessTest {
    @TempDir Path directory;

    @Test void stopsWithANamedNonterminalOperationBeforeAnyScenario() throws Exception {
        Path machine = machine();
        Path work = writeOwner(machine, "operation");
        Path operation = operation(work, "000130", "CONFIGURE", "unknown");

        IOException failure = assertThrows(IOException.class,
                () -> MachineReadiness.requireQuiescent(leases(), machine, "free-09-chinese"));

        String message = failure.getMessage();
        assertTrue(message.startsWith("BLOCKED: "), message);
        assertTrue(message.contains("free-09-chinese"), message);
        assertTrue(message.contains("nonterminal product operation"), message);
        assertTrue(message.contains("000130"), message);
        assertTrue(message.contains("kind=CONFIGURE"), message);
        assertTrue(message.contains("state=unknown"), message);
        assertTrue(message.contains(ownerPath(machine).toString()), message);
        assertTrue(message.contains(operation.toString()), message);
        assertTrue(message.contains("voyemu build"), message);
    }

    @Test void stopsOnAForeignRetainedOwnerEvenWithoutAnOperation() throws Exception {
        Path machine = machine();
        writeOwner(machine, "ready");

        IOException failure = assertThrows(IOException.class,
                () -> MachineReadiness.requireQuiescent(leases(), machine, null));

        assertTrue(failure.getMessage().contains("retained and requires reconciliation"), failure.getMessage());
        assertTrue(failure.getMessage().contains(machine.getFileName().toString()), failure.getMessage());
        assertTrue(failure.getMessage().contains(ownerPath(machine).toString()), failure.getMessage());
    }

    @Test void continuesOnACleanOrRetiredMachine() throws Exception {
        Path clean = machine();
        assertDoesNotThrow(() -> MachineReadiness.requireQuiescent(leases(), clean, "free-09-chinese"));

        Path complete = machine();
        writeOwner(complete, "complete");
        assertDoesNotThrow(() -> MachineReadiness.requireQuiescent(leases(), complete, "free-09-chinese"));

        Path retired = machine();
        writeOwner(retired, "retired-failed");
        assertDoesNotThrow(() -> MachineReadiness.requireQuiescent(leases(), retired, "free-09-chinese"));
    }

    @Test void terminalOperationDoesNotBlockANewRun() throws Exception {
        Path machine = machine();
        Path work = writeOwner(machine, "complete");
        operation(work, "000001", "INSTALL", "verified");

        assertDoesNotThrow(() -> MachineReadiness.requireQuiescent(leases(), machine, "free-09-chinese"));
    }

    @Test void runnerStopsWithTheGuardBeforeSelectingScenarios() throws Exception {
        Path machine = machine();
        Path work = writeOwner(machine, "operation");
        operation(work, "000130", "CONFIGURE", "unknown");
        withRunnerInputs(machine, () -> {
            IOException failure = assertThrows(IOException.class,
                    () -> EmulatorRun.main(new String[]{"check"}));
            assertTrue(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
            assertTrue(failure.getMessage().contains("nonterminal product operation"), failure.getMessage());
            assertTrue(failure.getMessage().contains("000130"), failure.getMessage());
        });
    }

    @Test void runnerContinuesWhenTheMachineIsClean() throws Exception {
        Path machine = machine();
        withRunnerInputs(machine, () -> {
            IOException failure = assertThrows(IOException.class,
                    () -> EmulatorRun.main(new String[]{"check"}));
            assertFalse(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
            assertTrue(failure.getMessage().contains("candidateDmg"), failure.getMessage());
        });
    }

    @Test void blockedRunnerProcessExitsWithANonzeroCode() throws Exception {
        Path machine = machine();
        Path work = writeOwner(machine, "operation");
        operation(work, "000130", "CONFIGURE", "unknown");
        var command = new java.util.ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        runnerProperties(machine).forEach((key, value) -> command.add("-D" + key + "=" + value));
        command.add("ru.voboost.voyemu.EmulatorRun");
        command.add("check");
        Path log = Files.createTempFile(directory, "runner-exit-", ".log");
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        assertTrue(process.waitFor(120, java.util.concurrent.TimeUnit.SECONDS), "runner did not finish");
        String output = Files.readString(log);
        assertNotEquals(0, process.exitValue(),
                "BLOCKED guard must exit non-zero:\n" + output);
        assertTrue(output.contains("BLOCKED: "), output);
        assertTrue(output.contains("nonterminal product operation"), output);
    }

    private java.util.Map<String, String> runnerProperties(Path machine) throws Exception {
        Path executable = Files.createFile(directory.resolve("voyemu-" + java.util.UUID.randomUUID()));
        assertTrue(executable.toFile().setExecutable(true));
        Path shared = directory.resolve("shared-" + java.util.UUID.randomUUID() + ".json");
        Path local = directory.resolve("local-" + java.util.UUID.randomUUID() + ".json");
        Files.writeString(shared, "{\"machines\":[\"test\"],\"roles\":{\"agents\":\"test\"}}");
        Files.writeString(local, "{\"voyemu\":\"" + executable + "\",\"machines\":{\"test\":{\"path\":\""
                + machine + "\"}}}");
        var properties = new java.util.HashMap<String, String>();
        properties.put("emulatorSuite", "agent-vehicle-restore-seats");
        properties.put("emulatorLeaseRoot", leases().toString());
        properties.put("testWorkDir", RunFiles.directory(directory.resolve("work-root")).toString());
        properties.put("voyemuConfig", shared.toString());
        properties.put("voyemuLocalConfig", local.toString());
        properties.put("machineName", "test");
        properties.put("scenario", "fresh");
        return properties;
    }

    private void withRunnerInputs(Path machine, org.junit.jupiter.api.function.Executable action) throws Exception {
        var properties = runnerProperties(machine);
        var original = new java.util.HashMap<String, String>();
        try {
            properties.forEach((key, value) -> original.put(key, System.setProperty(key, value)));
            try {
                action.execute();
            } catch (Throwable unexpected) {
                throw new RuntimeException(unexpected);
            }
        } finally {
            original.forEach((key, value) -> {
                if (value == null) System.clearProperty(key);
                else System.setProperty(key, value);
            });
        }
    }

    private Path leases() throws IOException {
        return RunFiles.directory(directory.resolve("leases"));
    }

    private Path machine() throws IOException {
        Path machine = Files.createDirectories(directory.resolve("machine-" + java.util.UUID.randomUUID()));
        Files.writeString(machine.resolve("runtime.json"),
                "{\"kind\":\"portable-guest-runtime\",\"profile\":\"free-09-chinese-20260106-6.0.3\"}");
        return machine;
    }

    private Path ownerPath(Path machine) throws IOException {
        return MachineReadiness.leaseDirectory(leases(), machine.toRealPath()).resolve("owner.json");
    }

    private Path writeOwner(Path machine, String state) throws IOException {
        Path owner = ownerPath(machine);
        Files.createDirectories(owner.getParent());
        String work = RunFiles.directory(directory.resolve("work-" + java.util.UUID.randomUUID())).toString();
        Files.writeString(owner, "{\"schemaVersion\":1,\"runId\":\"11111111-2222-3333-4444-555555555555\","
                + "\"machine\":\"" + machine.toRealPath() + "\",\"work\":\"" + work + "\",\"state\":\"" + state + "\"}");
        return Path.of(work);
    }

    private Path operation(Path work, String number, String kind, String state) throws IOException {
        Path file = work.resolve("operations").resolve(number).resolve("operation.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"schemaVersion\":1,\"runId\":\"11111111-2222-3333-4444-555555555555\","
                + "\"sessionId\":\"0123456789abcdef0123456789abcdef\",\"kind\":\"" + kind + "\","
                + "\"input\":{\"phase\":\"startup-rejection\"},\"state\":\"" + state + "\"}");
        return file;
    }

    @Test void terminalOwnerStatesDoNotBlockTheRunner() throws Exception {
        Path machine = machine();
        writeOwner(machine, "complete");
        withRunnerInputs(machine, () -> {
            IOException failure = assertThrows(IOException.class,
                    () -> EmulatorRun.main(new String[]{"check"}));
            assertFalse(failure.getMessage().startsWith("BLOCKED: "), failure.getMessage());
            assertTrue(failure.getMessage().contains("candidateDmg"), failure.getMessage());
        });
    }
}
