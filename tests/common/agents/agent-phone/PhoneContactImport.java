package ru.voboost.tests.agents;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import ru.voboost.voyemu.UiEvidence;
import ru.voboost.voyemu.VoyemuClient;

/** Evidence of OEM BluetoothPhone number import from an owned synthetic PBAP peer. */
public final class PhoneContactImport {
    private static final String OWNER = "com.qinggan.bluetoothphone";
    private static final String RESOURCE = OWNER + ":id/";

    public enum Mode { STOCK, ENABLED }
    record Contact(String name, String number) {}
    public record Proof(Mode mode, String session, String boot, long providerPid, long commandSequence,
                        long importSequence, String sourceInstance, String observationId, List<String> visibleNumbers) {}

    private PhoneContactImport() {}

    /**
     * Call with a phone snapshot after configuring, one after connecting and importing, and the
     * later Contacts tree. The caller fences the candidate and operations through the owned session.
     * Use fresh contact names for each mode so an earlier import cannot supply the observed rows.
     */
    public static Proof observe(String session, String boot, VoyemuClient.PhoneFixture fixture,
                                JsonObject before, JsonObject after, JsonObject tree) throws IOException {
        List<Contact> contacts = fixture.contacts().stream().map(contact -> new Contact(contact.name(), contact.number())).toList();
        Mode mode = switch (fixture) {
            case STOCK_BEFORE, STOCK_AFTER -> Mode.STOCK;
            case ENABLED, CYRILLIC_CALL -> Mode.ENABLED;
        };
        return observe(session, boot, contacts, mode, before, after, tree);
    }

    static Proof observe(String session, String boot, List<Contact> contacts, Mode mode,
                         JsonObject before, JsonObject after, JsonObject tree) throws IOException {
        if (contacts.size() != 2 || contacts.get(0).name().equals(contacts.get(1).name())
                || contacts.get(0).number().equals(contacts.get(1).number())
                || contacts.stream().anyMatch(contact -> contact.name().isBlank()
                    || !contact.number().matches("\\+7[0-9]{10}"))) {
            throw new IllegalArgumentException("two distinguishable synthetic contacts required");
        }
        try {
            JsonObject disconnected = peer(session, boot, before);
            JsonObject imported = peer(session, boot, after);
            long provider = number(after.get("provider_pid"));
            long priorCommand = number(before.get("sequence"));
            long command = number(after.get("sequence"));
            String incarnation = value(imported.get("incarnation"));
            if (provider < 1 || provider != number(before.get("provider_pid"))
                    || command <= priorCommand || command - priorCommand != 1
                    || incarnation.isBlank() || !incarnation.equals(value(disconnected.get("incarnation")))
                    || !bool(disconnected, "connected", false) || !bool(disconnected, "pbap_connected", false)
                    || !bool(imported, "connected", true) || !bool(imported, "pbap_connected", true)
                    || number(imported.get("sync_state")) != 97) {
                throw new IOException("completed PBAP import in the same peer is unproved");
            }
            requirePeerContacts(disconnected, contacts);
            requirePeerContacts(imported, contacts);
            long importedAt = importSequence(imported, number(disconnected.get("sequence")));
            String observation = value(tree.get("observation_id"));
            String source = value(tree.get("source_instance"));
            if (!"voyemu.ui.v1".equals(value(tree.get("format"))) || !"android.ui".equals(value(tree.get("source")))
                    || !session.equals(value(tree.get("session_id"))) || !boot.equals(value(tree.get("boot_id")))
                    || observation.isBlank() || source.isBlank() || !bool(tree, "complete", true)) {
                throw new IOException("current Phone UI observation is unproved");
            }
            return new Proof(mode, session, boot, provider, command, importedAt, source, observation,
                    visibleNumbers(UiEvidence.surface(tree, "primary"), contacts, mode));
        } catch (IllegalStateException | ClassCastException | NullPointerException malformed) {
            throw new IOException("malformed Phone evidence", malformed);
        }
    }

    private static JsonObject peer(String session, String boot, JsonObject envelope) throws IOException {
        if (number(envelope.get("schema")) != 1 || !bool(envelope, "synthetic", true)
                || !session.equals(value(envelope.get("session_id")))
                || !boot.equals(value(envelope.get("boot_id")))) {
            throw new IOException("Phone peer session or boot differs");
        }
        JsonObject data = envelope.getAsJsonObject("data");
        if (!bool(data, "ok", true)) throw new IOException("Phone peer state unavailable");
        return data;
    }

    private static void requirePeerContacts(JsonObject data, List<Contact> configured) throws IOException {
        Set<Contact> delivered = new HashSet<>();
        for (JsonElement element : data.getAsJsonArray("contacts")) {
            JsonObject contact = element.getAsJsonObject();
            if (!delivered.add(new Contact(value(contact.get("name")), value(contact.get("number"))))) {
                throw new IOException("Phone peer contacts are ambiguous");
            }
        }
        if (!delivered.equals(Set.copyOf(configured))) throw new IOException("Phone peer contacts differ");
    }

    private static long importSequence(JsonObject data, long before) throws IOException {
        long latest = number(data.get("sequence"));
        long connected = 0;
        long imported = 0;
        for (JsonElement element : data.getAsJsonArray("events")) {
            String event = value(element);
            int separator = event.indexOf(':');
            if (separator < 1) throw new IOException("malformed Phone peer event");
            long sequence = natural(event.substring(0, separator));
            if (sequence > latest) throw new IOException("Phone peer event is ahead of its snapshot");
            if (sequence <= before) continue;
            switch (event.substring(separator + 1)) {
                case "connect" -> {
                    if (connected != 0) throw new IOException("multiple Phone connect events");
                    connected = sequence;
                }
                case "pbap_contacts" -> imported = Math.max(imported, sequence);
                default -> { }
            }
        }
        if (connected == 0 || imported <= connected) {
            throw new IOException("Phone peer has no fresh PBAP import following connect");
        }
        return imported;
    }

    private static List<String> visibleNumbers(JsonObject surface, List<Contact> contacts, Mode mode) throws IOException {
        Map<String, JsonObject> nodes = contactNodes(surface);
        JsonObject list = contactList(nodes);
        List<String> numbers = new ArrayList<>();
        for (Contact contact : contacts) {
            JsonObject row = contactRow(nodes, list, contact.name());
            String actual = contactNumber(nodes, row);
            String expected = mode == Mode.ENABLED ? contact.number() : contact.number().substring(1);
            if (!expected.equals(actual)) throw new IOException("contact number differs from expected " + mode + " form");
            numbers.add(actual);
        }
        return List.copyOf(numbers);
    }

    public static String dialRow(JsonObject tree, VoyemuClient.PhoneContact contact) throws IOException {
        Map<String, JsonObject> nodes = contactNodes(UiEvidence.surface(tree, "primary"));
        JsonObject row = contactRow(nodes, contactList(nodes), contact.name());
        if (!contact.number().equals(contactNumber(nodes, row))) {
            throw new IOException("admitted OEM Contacts row lacks its imported international number");
        }
        return value(row.get("id"));
    }

    private static Map<String, JsonObject> contactNodes(JsonObject surface) throws IOException {
        surface = UiEvidence.readable(surface);
        if (!"ok".equals(value(surface.get("status"))) || !bool(surface, "complete", true)) {
            throw new IOException("Phone Contacts screen coverage is incomplete");
        }
        Set<String> windows = new HashSet<>();
        for (JsonElement element : surface.getAsJsonArray("windows")) {
            JsonObject window = element.getAsJsonObject();
            if (OWNER.equals(value(window.get("package"))) && "1".equals(identity(window.get("type")))
                    && bool(window, "read_complete", true)) {
                String id = identity(window.get("id"));
                if (id.isBlank() || !windows.add(id)) throw new IOException("Phone window identity is ambiguous");
            }
        }
        Map<String, JsonObject> nodes = new HashMap<>();
        for (JsonElement element : surface.getAsJsonArray("nodes")) {
            JsonObject node = element.getAsJsonObject();
            if (windows.contains(identity(node.get("window_id"))) && OWNER.equals(value(node.get("package")))
                    && bool(node, "present", true) && bool(node, "visible", true)) {
                String id = value(node.get("id"));
                if (id.isBlank() || nodes.putIfAbsent(id, node) != null) {
                    throw new IOException("Phone node identity is ambiguous");
                }
            }
        }
        return nodes;
    }

    private static JsonObject contactList(Map<String, JsonObject> nodes) throws IOException {
        return unique(nodes.values().stream().filter(node -> resource(node, "rv_contact")
                && ancestor(node, nodes, "ll_contacts") != null).toList(), "Contacts list");
    }

    private static JsonObject contactRow(Map<String, JsonObject> nodes, JsonObject list, String name) throws IOException {
        JsonObject label = unique(nodes.values().stream().filter(node -> resource(node, "tv_name")
                && name.equals(value(node.get("text")))
                && ancestor(node, nodes, "rv_contact") == list).toList(), "contact name");
        JsonObject row = ancestor(label, nodes, "info_rl");
        if (row == null || ancestor(row, nodes, "rv_contact") != list) {
            throw new IOException("contact name has no owning Contacts row");
        }
        return row;
    }

    private static String contactNumber(Map<String, JsonObject> nodes, JsonObject row) throws IOException {
        return value(unique(nodes.values().stream().filter(node -> resource(node, "tv_phone")
                && ancestor(node, nodes, "info_rl") == row).toList(), "contact number").get("text"));
    }

    private static JsonObject unique(List<JsonObject> candidates, String role) throws IOException {
        if (candidates.size() != 1) throw new IOException("unique visible Phone " + role + " unavailable");
        return candidates.get(0);
    }

    private static JsonObject ancestor(JsonObject node, Map<String, JsonObject> nodes, String resource) {
        String window = identity(node.get("window_id"));
        for (int depth = 0; depth < nodes.size(); depth++) {
            node = nodes.get(value(node.get("parent")));
            if (node == null || !window.equals(identity(node.get("window_id")))) return null;
            if (resource(node, resource)) return node;
        }
        return null;
    }

    private static boolean resource(JsonObject node, String name) {
        return (RESOURCE + name).equals(value(node.get("resource_id")));
    }

    private static String value(JsonElement field) {
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : "";
    }

    private static String identity(JsonElement field) {
        return field != null && field.isJsonPrimitive() ? field.getAsString() : "";
    }

    private static boolean bool(JsonObject object, String name, boolean expected) {
        JsonElement field = object.get(name);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isBoolean()
                && field.getAsBoolean() == expected;
    }

    private static long number(JsonElement field) throws IOException {
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Phone sequence or identity has no integer value");
        }
        return natural(field.getAsString());
    }

    private static long natural(String value) throws IOException {
        if (!value.matches("0|[1-9][0-9]{0,18}")) throw new IOException("invalid Phone sequence or identity");
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException malformed) {
            throw new IOException("Phone sequence or identity is out of range", malformed);
        }
    }
}

