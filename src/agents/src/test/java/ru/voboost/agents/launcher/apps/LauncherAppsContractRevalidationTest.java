package ru.voboost.agents.launcher.apps;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;

import org.junit.jupiter.api.Test;

import ru.voboost.agents.AgentContractCatalog;
import ru.voboost.agents.AgentContractDefinition;
import ru.voboost.agents.AgentContractExecutor;
import ru.voboost.agents.AgentContractSelection;
import ru.voboost.agents.AgentContractSelector;

class LauncherAppsContractRevalidationTest {
    @Test
    void stopRetainsFirstFailureAndKeepsBindingForCleanupRetry() throws Exception {
        RuntimeException rollback = new IllegalStateException("rollback");
        RuntimeException hooks = new IllegalArgumentException("hooks");
        RuntimeException accumulated = LauncherAppsRuntime.appendCleanupFailure(null, rollback);
        accumulated = LauncherAppsRuntime.appendCleanupFailure(accumulated, hooks);
        assertSame(rollback, accumulated);
        assertSame(hooks, accumulated.getSuppressed()[0]);
    }

    @Test
    void rollbackCannotTreatAccountResolutionFailureAsComplete() {
        org.junit.jupiter.api.Assertions.assertEquals(
                "guest", LauncherAppsAccountScope.normalizeSetupAccountId(null));
        for (String id : new String[] {null, ""}) {
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> LauncherAppsAccountScope.requireResolvedAccountId(id));
        }
    }

    @Test
    void contractDriftAbortsBeforeHandlesCanBeInstalled() {
        MutableExecutor executor = new MutableExecutor();
        AgentContractDefinition definition =
                new AgentContractDefinition(
                        "launcher-apps",
                        LauncherAppsContractSelector.MODERN,
                        new AgentContractDefinition.MatchNode(
                                AgentContractDefinition.MatchKind.CLASS,
                                new AgentContractDefinition.MatchNode[0],
                                null,
                                "test.Launcher",
                                null,
                                null,
                                null,
                                null,
                                null),
                        new AgentContractDefinition.SemanticDefinition[0],
                        new AgentContractDefinition.ReadDefinition[0],
                        new AgentContractDefinition.ActionDefinition[0],
                        new AgentContractDefinition.VerificationDefinition[0],
                        new AgentContractDefinition.BindingDefinition[0]);
        AgentContractCatalog catalog =
                new AgentContractCatalog(
                        1, "launcher-apps", "test", Collections.singletonList(definition));
        AgentContractSelection selection =
                new AgentContractSelector().select("launcher-apps", executor, catalog);
        assertTrue(selection.isSelected());
        LauncherAppsCapabilities capabilities =
                new LauncherAppsCapabilities(selection.bind(executor));

        executor.present = false;
        boolean rejected = false;
        try {
            capabilities.requireCurrentContract();
        } catch (IllegalStateException expected) {
            rejected = true;
        } finally {
            capabilities.close();
        }
        assertTrue(rejected, "contract drift must abort the delayed hook transaction");
    }

    private static final class MutableExecutor extends AgentContractExecutor {
        boolean present = true;

        @Override
        public String packageName() {
            return "com.qinggan.app.launcher";
        }

        @Override
        public String processName() {
            return "com.qinggan.app.launcher";
        }

        @Override
        public boolean hasClass(String name) {
            return present;
        }

        @Override
        public boolean hasMethod(String owner, String name, String descriptor, boolean isStatic) {
            return false;
        }

        @Override
        public boolean hasField(String owner, String name, String descriptor, boolean isStatic) {
            return false;
        }

        @Override
        public boolean hasService(String name) {
            return false;
        }

        @Override
        public Object readStaticFieldMember(
                String owner,
                String name,
                String descriptor,
                String member,
                String memberDescriptor) {
            return null;
        }

        @Override
        public Object read(AgentContractDefinition.ReadDefinition definition) {
            return null;
        }

        @Override
        public ActionResult execute(AgentContractDefinition.ActionDefinition action) {
            return null;
        }

        @Override
        public ObserverHandle observe(
                java.util.List<AgentContractDefinition.ReadDefinition> reads, Runnable callback) {
            return new ObserverHandle() {
                @Override
                public void close() {}
            };
        }

        @Override
        public void close() {}
    }
}
