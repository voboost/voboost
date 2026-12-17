package ru.voboost.agents.keyboard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

class KeyboardDocumentationParityTest {
    @Test
    void keyboardInputsAreWellFormed() throws Exception {
        for (String input : new String[] {"en/KeyboardEnAgent.json", "ru/KeyboardRuAgent.json"}) {
            new CanonicalJsonValidator(
                            new String(Files.readAllBytes(source(input)), StandardCharsets.UTF_8))
                    .validate();
        }
    }

    @Test
    void authoredRussianLayoutIsCanonicalFourSpaceJson() throws Exception {
        byte[] bytes = Files.readAllBytes(source("ru/KeyboardRuLayout.json"));
        String raw = new String(bytes, StandardCharsets.UTF_8);
        assertTrue(
                java.util.Arrays.equals(bytes, raw.getBytes(StandardCharsets.UTF_8)),
                "layout must be valid UTF-8");
        new CanonicalJsonValidator(raw).validate();
    }

    @Test
    void canonicalValidatorRejectsNonAsciiHexAndNonCanonicalStructures() {
        String fullwidthHex = "{\n    \"x\": \"\\" + "uＦ９Ｆ９\"\n}\n";
        assertInvalid(fullwidthHex);
        assertInvalid("{\n    \"a\": 1, \"b\": 2\n}\n");
        assertInvalid("{\"a\": [1, 2]}\n");
        assertInvalid("{\n    \"a\": 1 \n}\n");
        assertInvalid("{\n    \"a\": 1,\n    \"a\": 2\n}\n");
    }

    private static void assertInvalid(String candidate) {
        try {
            new CanonicalJsonValidator(candidate).validate();
        } catch (AssertionError expected) {
            return;
        }
        throw new AssertionError("validator accepted non-canonical JSON: " + candidate);
    }

    private static Path source(String relative) {
        Path path = Paths.get("src/main/java/ru/voboost/agents/keyboard").resolve(relative);
        if (Files.isRegularFile(path)) return path;
        Path projectPath = Paths.get("agents").resolve(path);
        if (Files.isRegularFile(projectPath)) return projectPath;
        Path shared = Paths.get("src/main/java/ru/voboost/agents/keyboard").resolve(relative);
        if (Files.isRegularFile(shared)) return shared;
        return Paths.get("agents").resolve(shared);
    }

    /** Strict JSON grammar plus the repository's canonical four-space rendering. */
    private static final class CanonicalJsonValidator {
        private final String text;
        private int offset;

        CanonicalJsonValidator(String text) {
            this.text = text;
        }

        void validate() {
            assertFalse(text.indexOf('\t') >= 0, "JSON must not contain tabs");
            assertFalse(
                    text.contains(" \n") || text.contains("\r"),
                    "JSON must not contain trailing whitespace or CR");
            value(0);
            expect('\n');
            assertTrue(offset == text.length(), "exactly one final newline is required");
        }

        private void value(int depth) {
            char current = peek();
            if (current == '{') object(depth);
            else if (current == '[') array(depth);
            else if (current == '"') string();
            else if (current == 't') literal("true");
            else if (current == 'f') literal("false");
            else if (current == 'n') literal("null");
            else number();
        }

        private void object(int depth) {
            expect('{');
            if (peek() == '}') throw failure("empty objects must be expanded");
            expect('\n');
            Set<String> keys = new HashSet<>();
            while (true) {
                indent(depth + 1);
                String key = string();
                assertTrue(keys.add(key), "duplicate JSON object member: " + key);
                literal(": ");
                value(depth + 1);
                if (peek() == ',') {
                    expect(',');
                    expect('\n');
                } else {
                    expect('\n');
                    indent(depth);
                    expect('}');
                    return;
                }
            }
        }

        private void array(int depth) {
            expect('[');
            if (peek() == ']') throw failure("empty arrays must be expanded");
            expect('\n');
            while (true) {
                indent(depth + 1);
                value(depth + 1);
                if (peek() == ',') {
                    expect(',');
                    expect('\n');
                } else {
                    expect('\n');
                    indent(depth);
                    expect(']');
                    return;
                }
            }
        }

        private String string() {
            expect('"');
            StringBuilder value = new StringBuilder();
            while (true) {
                char current = next();
                if (current == '"') return value.toString();
                if (current < 0x20) throw failure("unescaped control character");
                if (current == '\\') {
                    char escaped = next();
                    if ("\"\\/".indexOf(escaped) >= 0) {
                        value.append(escaped);
                        continue;
                    }
                    if ("bfnrt".indexOf(escaped) >= 0) {
                        if (escaped == 'b') value.append('\b');
                        else if (escaped == 'f') value.append('\f');
                        else if (escaped == 'n') value.append('\n');
                        else if (escaped == 'r') value.append('\r');
                        else value.append('\t');
                        continue;
                    }
                    if (escaped != 'u') throw failure("invalid string escape");
                    StringBuilder hex = new StringBuilder();
                    for (int index = 0; index < 4; index++) {
                        char digit = next();
                        if (!isAsciiHex(digit)) throw failure("invalid unicode escape");
                        hex.append(digit);
                    }
                    value.append((char) Integer.parseInt(hex.toString(), 16));
                } else {
                    value.append(current);
                }
            }
        }

        private void number() {
            int start = offset;
            if (peek() == '-') offset++;
            if (peek() == '0') offset++;
            else digits();
            if (peek() == '.') {
                offset++;
                digits();
            }
            if (peek() == 'e' || peek() == 'E') {
                offset++;
                if (peek() == '+' || peek() == '-') offset++;
                digits();
            }
            assertTrue(offset > start, "number expected at character " + start);
        }

        private void digits() {
            int start = offset;
            while (peek() >= '0' && peek() <= '9') offset++;
            assertTrue(offset > start, "digit expected at character " + start);
        }

        private boolean isAsciiHex(char value) {
            return (value >= '0' && value <= '9')
                    || (value >= 'A' && value <= 'F')
                    || (value >= 'a' && value <= 'f');
        }

        private void indent(int depth) {
            for (int count = 0; count < depth * 4; count++) expect(' ');
        }

        private void literal(String expected) {
            for (int index = 0; index < expected.length(); index++) expect(expected.charAt(index));
        }

        private void expect(char expected) {
            char actual = next();
            if (actual != expected)
                throw failure("expected '" + expected + "', got '" + actual + "'");
        }

        private char peek() {
            return offset < text.length() ? text.charAt(offset) : '\0';
        }

        private char next() {
            if (offset >= text.length()) throw failure("unexpected end of input");
            return text.charAt(offset++);
        }

        private AssertionError failure(String message) {
            return new AssertionError(message + " at character " + offset);
        }
    }
}
