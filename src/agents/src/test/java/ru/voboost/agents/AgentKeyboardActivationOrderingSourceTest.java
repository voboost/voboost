package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import ru.voboost.agents.keyboard.en.KeyboardEnAgent;
import ru.voboost.agents.keyboard.ru.KeyboardRuAgent;

class AgentKeyboardActivationOrderingSourceTest {
    @Test
    void keyboardEnDrainsCallbacksBeforeRemovingHooksOnStop() throws Exception {
        KeyboardEnAgent en = new KeyboardEnAgent();
        verifyStop(en, en::stop);
    }

    @Test
    void keyboardRuDrainsCallbacksBeforeRemovingHooksOnStop() throws Exception {
        KeyboardRuAgent ru = new KeyboardRuAgent();
        verifyStop(ru, ru::stop);
    }

    private static Object fixture(Object agent, String name) throws Exception {
        Field field = agent.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(agent);
    }

    @SuppressWarnings("unchecked")
    private static void verifyStop(Object agent, Runnable stop) throws Exception {
        AgentCallbackFence fence = (AgentCallbackFence) fixture(agent, "callbackFence");
        List<HookHandle> hooks = (List<HookHandle>) fixture(agent, "hooks");
        List<Integer> attempts = new ArrayList<>();
        for (int id : new int[] {1, 2, 3}) {
            hooks.add(
                    new HookHandle() {
                        boolean installed = true;

                        public boolean installed() {
                            return installed;
                        }

                        public void unhook() {
                            attempts.add(id);
                            installed = id == 2 && attempts.size() == 2;
                        }
                    });
        }
        fence.open();
        try (AgentCallbackFence.Ticket ticket = fence.enter()) {
            assertNotNull(ticket);
            assertThrows(IllegalStateException.class, stop::run);
            assertNull(fence.enter());
            assertTrue(attempts.isEmpty());
        }
        assertThrows(IllegalStateException.class, stop::run);
        assertEquals(Arrays.asList(3, 2, 1), attempts);
        assertNull(fence.enter());
        stop.run();
        stop.run();
        assertEquals(Arrays.asList(3, 2, 1, 2), attempts);
        assertTrue(hooks.isEmpty());
    }
}
