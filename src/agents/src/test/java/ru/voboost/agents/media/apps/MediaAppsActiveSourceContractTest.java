package ru.voboost.agents.media.apps;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

class MediaAppsActiveSourceContractTest {
    @Test
    void disappearedSelectionIsClearedUnlessAnotherProcessAlreadyReplacedIt() {
        Map<String, String> writes = new HashMap<>();
        MediaAppsActiveSource.Backend backend =
                new MediaAppsActiveSource.Backend() {
                    public boolean set(String owner, String key, String value) {
                        writes.put(owner + "/" + key, value);
                        return true;
                    }

                    public String get(String owner, String key) {
                        return writes.get(owner + "/" + key);
                    }

                    public boolean clearIf(String owner, String key, String expected) {
                        return writes.remove(owner + "/" + key, expected);
                    }
                };
        MediaAppsActiveSource writer = MediaAppsActiveSource.over(backend);
        MediaAppsActiveSource reader = MediaAppsActiveSource.over(backend);
        MediaAppsAppCatalog.Entry current =
                new MediaAppsAppCatalog.Entry(
                        "com.example.current", "Service", "Launch", "Current", 1L);
        MediaAppsAppCatalog catalog =
                MediaAppsAppCatalog.create(2, Collections.singletonList(current), Locale.ROOT);
        assertTrue(writer.publish("com.example.gone"));
        String snapshot = reader.resolve();
        assertEquals("com.example.gone", snapshot);
        assertEquals(
                Collections.singletonMap("media-apps/media-selected-package", snapshot), writes);
        assertNull(MediaAppsRuntimeBase.reconcileSelection(catalog, null, snapshot, reader));
        assertTrue(writes.isEmpty());
        assertTrue(writer.publish(current.packageName()));
        assertSame(
                current, MediaAppsRuntimeBase.reconcileSelection(catalog, null, snapshot, reader));
        assertEquals(current.packageName(), reader.resolve());
    }
}
