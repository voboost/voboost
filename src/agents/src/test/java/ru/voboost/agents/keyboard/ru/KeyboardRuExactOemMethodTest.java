package ru.voboost.agents.keyboard.ru;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import ru.voboost.agents.AgentContractDefinition;
import ru.voboost.agents.keyboard.KeyboardContracts;

class KeyboardRuExactOemMethodTest {
    @Test
    void declarativeCatalogPinsCanonicalFree603Descriptors() {
        assertEquals(2, KeyboardContracts.catalog().contracts().size());
        for (AgentContractDefinition contract : KeyboardContracts.catalog().contracts()) {
            assertEquals(
                    "(Landroid/view/inputmethod/InputConnection;Landroid/view/KeyEvent;ZZ)Z",
                    contract.bindings().get("processor-process-key").descriptor);
            assertEquals(
                    "(Landroid/content/Context;Ljava/lang/CharSequence;I)Lcom/pateo/material/dialog/DelayDialog;",
                    contract.bindings().get("toast-make-text").descriptor);
        }
    }
}
