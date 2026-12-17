package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import ru.voboost.agents.vehicle.drive.forcedev.VehicleDriveForcedEvContracts;

class AgentContractGeneratedCatalogTest {
    private static final Path SOURCE =
            Paths.get(
                    "src/main/java/ru/voboost/agents/vehicle/drive/forcedev/"
                            + "VehicleDriveForcedEvContracts.json");

    @Test
    void generatedTypedCatalogCarriesSchemaIdsAndExactSourceDigest() throws Exception {
        AgentContractCatalog catalog = VehicleDriveForcedEvContracts.catalog();
        assertEquals(1, catalog.schemaVersion());
        assertEquals("vehicle-drive-forced-ev", catalog.feature());
        assertEquals(4, catalog.contracts().size());
        assertEquals("free-ui-intent-v1", catalog.contracts().get(0).id());
        assertEquals("dreamer-ui-intent-v1", catalog.contracts().get(1).id());
        assertEquals("free-launcher-intent", catalog.contracts().get(2).id());
        assertEquals("canbus-command-v1", catalog.contracts().get(3).id());
        assertEquals(
                hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(SOURCE))),
                VehicleDriveForcedEvContracts.SOURCE_SHA256);
        assertEquals(VehicleDriveForcedEvContracts.SOURCE_SHA256, catalog.sourceSha256());
        assertEquals(
                java.util.Arrays.asList(
                        "free-ui-intent-v1",
                        "dreamer-ui-intent-v1",
                        "free-launcher-intent",
                        "canbus-command-v1"),
                VehicleDriveForcedEvContracts.contractIds());
        org.junit.jupiter.api.Assertions.assertThrows(
                UnsupportedOperationException.class,
                new Executable() {
                    @Override
                    public void execute() {
                        VehicleDriveForcedEvContracts.contractIds().set(0, "changed");
                    }
                });
        org.junit.jupiter.api.Assertions.assertThrows(
                UnsupportedOperationException.class,
                new Executable() {
                    @Override
                    public void execute() {
                        catalog.contracts().clear();
                    }
                });
    }

    private static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }
}
