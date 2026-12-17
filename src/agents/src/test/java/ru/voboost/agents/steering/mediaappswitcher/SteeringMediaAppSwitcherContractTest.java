package ru.voboost.agents.steering.mediaappswitcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SteeringMediaAppSwitcherContractTest {
    @Test
    void contractPinsStableNamedKeyManagerAbiWithoutArtifactIdentity() {
        ru.voboost.agents.AgentContractCatalog catalog =
                SteeringMediaAppSwitcherContracts.catalog();
        assertEquals(1, catalog.schemaVersion());
        assertEquals("steering-media-app-switcher", catalog.feature());
        assertEquals(1, catalog.contracts().size());
        ru.voboost.agents.AgentContractDefinition contract = catalog.contracts().get(0);
        assertEquals("qinggan-translator-sink-v1", contract.id());
        String owner = "com.qinggan.keymanager.service.sinks.TranslatorSink";
        assertEquals(owner, contract.bindings().get("translate").owner);
        assertEquals("translate", contract.bindings().get("translate").member);
        assertEquals(
                "(Landroid/view/KeyEvent;)Ljava/util/List;",
                contract.bindings().get("translate").descriptor);
        assertTrue(
                contract.match().children.stream()
                        .anyMatch(
                                node ->
                                        "com.qinggan.keymanager.service.engine.KeyManagerSink"
                                                .equals(node.name)));
        assertTrue(
                contract.match().children.stream()
                        .anyMatch(
                                node ->
                                        owner.equals(node.owner)
                                                && "onKeyEvent".equals(node.name)
                                                && "(Landroid/view/KeyEvent;)Z"
                                                        .equals(node.descriptor)));
    }

    @Test
    void productionSelectsTheContractBeforeSharedHookRegistration() {
        java.util.List<String> effects = new java.util.ArrayList<>();
        ru.voboost.agents.AgentHookTestFixtures.Recorder recorder =
                new ru.voboost.agents.AgentHookTestFixtures.Recorder() {
                    public void installed(
                            java.lang.reflect.Method target,
                            ru.voboost.agents.HookCallback callback) {
                        effects.add("install");
                    }

                    public void uninstalled(java.lang.reflect.Member target) {
                        effects.add("remove");
                    }
                };
        SteeringMediaAppSwitcherAgent agent = new SteeringMediaAppSwitcherAgent();
        ru.voboost.agents.AgentContext unavailable =
                ru.voboost.agents.AgentHookTestFixtures.context(
                        "steering-media-app-switcher",
                        ru.voboost.agents.AgentHookTestFixtures.hookEngine(recorder));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class, () -> agent.start(unavailable));
        agent.stop();
        agent.stop();
        assertTrue(effects.isEmpty());
    }
}
