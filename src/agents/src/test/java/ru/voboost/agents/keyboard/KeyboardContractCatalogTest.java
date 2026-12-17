package ru.voboost.agents.keyboard;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

import org.junit.jupiter.api.Test;

class KeyboardContractCatalogTest {
    @Test
    void generatedCatalogSelectsOnlyTheTwoStructuralAbiFamilies() {
        assertEquals("keyboard-layout", KeyboardContracts.catalog().feature());
        assertEquals(
                Set.of(KeyboardContractRuntime.COMMON, KeyboardContractRuntime.LIFECYCLE),
                Set.copyOf(KeyboardContracts.contractIds()));
    }
}
