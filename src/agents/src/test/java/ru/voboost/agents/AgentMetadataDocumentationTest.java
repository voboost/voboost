package ru.voboost.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class AgentMetadataDocumentationTest {
    private static final List<String> EXPECTED_AGENT_IDS =
            Arrays.asList(
                    "font-cyrillic",
                    "i18n-en",
                    "i18n-ru",
                    "keyboard-en",
                    "keyboard-ru",
                    "launcher",
                    "login-activation-skip",
                    "media-apps",
                    "media-popup-external-apps",
                    "phone",
                    "settings",
                    "settings-engineering-menu",
                    "steering-media-app-switcher",
                    "steering-media-session",
                    "vehicle-display-auto-lift",
                    "vehicle-drive-forced-ev",
                    "vehicle-drive-outing",
                    "vehicle-drive-pedestrian-warning",
                    "vehicle-restore-drive",
                    "vehicle-restore-seats");

    @Test
    void exactAndroidCatalog() throws Exception {
        List<Path> metadataFiles = new ArrayList<>();
        collectMetadata(Paths.get("src/main/java").toFile(), metadataFiles);
        assertMetadataInventory(metadataFiles);
    }

    private static void assertMetadataInventory(List<Path> metadataFiles) throws Exception {
        List<String> actual = new ArrayList<>();
        for (Path path : metadataFiles) {
            JSONObject metadata = readJson(path);
            actual.add(metadata.getString("id"));
        }
        Collections.sort(actual);
        assertEquals(EXPECTED_AGENT_IDS, actual, "audit the exact finite metadata catalog");
    }

    private static void collectMetadata(File directory, List<Path> destination) {
        File[] children = directory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectMetadata(child, destination);
            } else if (child.getName().endsWith("Agent.json")) {
                destination.add(child.toPath());
            }
        }
    }

    private static JSONObject readJson(Path path) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
    }
}
