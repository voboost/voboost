package ru.voboost.tests.agents;

import java.io.IOException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import ru.voboost.tests.RunFiles;
import ru.voboost.voyemu.EmulatorFixture;
import ru.voboost.voyemu.EmulatorPreparation;

@Tag("emulator-workflow")
@ExtendWith(EmulatorFixture.class)
class AgentKeyboard {
    @Test
    @ru.voboost.voyemu.CoversAgent({"keyboard-en", "keyboard-ru"})
    void englishOnlyCommitsLatinText(EmulatorPreparation prepared) throws Exception {
        verify(prepared, 10, "moscow");
    }

    @Test
    @ru.voboost.voyemu.CoversAgent({"keyboard-ru", "keyboard-en"})
    void russianAndEnglishSwitchAndPreserveText(EmulatorPreparation prepared) throws Exception {
        verify(prepared, 11, "Москваmoscow");
    }

    @Test
    @ru.voboost.voyemu.CoversAgent(value = {"font-cyrillic", "keyboard-en", "keyboard-ru"}, partial = true)
    void commitsCyrillicThroughTheOriginalEditor(EmulatorPreparation prepared) throws Exception {
        verify(prepared, 9, "Москва");
    }

    private static void verify(EmulatorPreparation prepared, int number, String committed) throws Exception {
        if (prepared == null) throw new IOException("Run emulatorStart before the keyboard case");
        var file = prepared.installer.verifyKeyboardFunctional(prepared.catalog, number);
        var proof = RunFiles.read(file);
        String status = proof.get("semanticInputStatus").getAsString();
        String diagnostic = "Keyboard case " + number + ": " + proof.get("reason").getAsString() + ". Evidence: " + file;
        if ("BLOCKED".equals(status)) throw EmulatorFixture.blocked(diagnostic);
        if (!"PASS".equals(status) || !committed.equals(proof.get("committed").getAsString())) {
            throw new IOException(diagnostic);
        }
    }
}
