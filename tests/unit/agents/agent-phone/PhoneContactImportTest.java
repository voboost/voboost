package ru.voboost.tests.agents;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class PhoneContactImportTest {
    private static final String OWNER = "com.qinggan.bluetoothphone";
    private static final String SESSION = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String BOOT = "e780aa14-21e8-4210-910c-b426a68b7570";
    private static final List<PhoneContactImport.Contact> CONTACTS = List.of(
            new PhoneContactImport.Contact("Иван Иванов", "+70000000001"),
            new PhoneContactImport.Contact("Анна Петрова", "+70000000002"));

    @Test
    void distinguishesStockNumbersFromPreservedPlusInTheContactsList() throws Exception {
        var off = read(PhoneContactImport.Mode.STOCK, tree("70000000001", "70000000002"));
        var on = read(PhoneContactImport.Mode.ENABLED, tree("+70000000001", "+70000000002"));
        assertEquals(10L, off.importSequence());
        assertEquals("capture-33", on.observationId());
        assertEquals(List.of("+70000000001", "+70000000002"), on.visibleNumbers());
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.ENABLED, tree("70000000001", "70000000002")));
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.STOCK, tree("+70000000001", "+70000000002")));
    }

    @Test
    void rejectsPeerStateWithoutFreshImport() {
        JsonObject after = peer(true);
        after.getAsJsonObject("data").getAsJsonArray("events").set(1, new JsonPrimitive("8:pbap_contacts"));
        assertThrows(IOException.class, () -> PhoneContactImport.observe(SESSION, BOOT, CONTACTS,
                PhoneContactImport.Mode.ENABLED, peer(false), after, tree("+70000000001", "+70000000002")));
    }

    @Test
    void rejectsAnImportWithoutTheInterveningConnect() {
        JsonObject after = peer(true);
        after.getAsJsonObject("data").getAsJsonArray("events").set(0, new JsonPrimitive("9:configure"));
        assertThrows(IOException.class, () -> PhoneContactImport.observe(SESSION, BOOT, CONTACTS,
                PhoneContactImport.Mode.ENABLED, peer(false), after, tree("+70000000001", "+70000000002")));
    }

    @Test
    void rejectsNumbersInOtherContactRowsEvenWhenBothAreVisible() {
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.ENABLED, tree("+70000000002", "+70000000001")));
    }

    @Test
    void rejectsAContactFromAnotherWindowAndAnIncompleteTree() {
        JsonObject wrongWindow = tree("+70000000001", "+70000000002");
        wrongWindow.getAsJsonArray("screens").get(0).getAsJsonObject().getAsJsonArray("nodes")
                .get(3).getAsJsonObject().addProperty("window_id", 99);
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.ENABLED, wrongWindow));

        JsonObject partial = tree("+70000000001", "+70000000002");
        partial.getAsJsonArray("screens").get(0).getAsJsonObject().addProperty("complete", false);
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.ENABLED, partial));
    }

    @Test
    void rejectsForeignBootOrPeerProvider() {
        JsonObject foreignTree = tree("+70000000001", "+70000000002");
        foreignTree.addProperty("boot_id", "foreign");
        assertThrows(IOException.class, () -> read(PhoneContactImport.Mode.ENABLED, foreignTree));

        JsonObject after = peer(true);
        after.addProperty("provider_pid", 92);
        assertThrows(IOException.class, () -> PhoneContactImport.observe(SESSION, BOOT, CONTACTS,
                PhoneContactImport.Mode.ENABLED, peer(false), after, tree("+70000000001", "+70000000002")));
    }

    private static PhoneContactImport.Proof read(PhoneContactImport.Mode mode, JsonObject tree) throws IOException {
        return PhoneContactImport.observe(SESSION, BOOT, CONTACTS, mode, peer(false), peer(true), tree);
    }

    private static JsonObject peer(boolean connected) {
        return JsonParser.parseString("""
                {"schema":1,"synthetic":true,"session_id":"%s","boot_id":"%s","provider_pid":91,"sequence":%d,
                  "data":{"ok":true,"incarnation":"b2d6bc0f-8199-4827-9229-dfb145ca9a65","sequence":%d,
                    "connected":%s,"pbap_connected":%s,"sync_state":%d,
                    "contacts":[{"name":"Иван Иванов","number":"+70000000001"},{"name":"Анна Петрова","number":"+70000000002"}],
                    "events":%s}}
                """.formatted(SESSION, BOOT, connected ? 4 : 3, connected ? 10 : 8, connected, connected,
                connected ? 97 : 0, connected ? "[\"9:connect\",\"10:pbap_contacts\"]" : "[\"8:configure\"]"))
                .getAsJsonObject();
    }

    private static JsonObject tree(String first, String second) {
        return JsonParser.parseString("""
                {"format":"voyemu.ui.v1","source":"android.ui","session_id":"%s","boot_id":"%s",
                  "observation_id":"capture-33","source_instance":"current-android-ui","complete":true,
                  "screens":[{"screen":"primary","status":"ok","complete":true,
                    "windows":[{"id":1,"type":1,"package":"%s"}],
                    "nodes":[%s,%s,%s,%s,%s,%s,%s,%s]}]}
                """.formatted(SESSION, BOOT, OWNER,
                node("contacts", "", "ll_contacts", ""), node("list", "contacts", "rv_contact", ""),
                node("row1", "list", "info_rl", ""), node("name1", "row1", "tv_name", "Иван Иванов"),
                node("number1", "row1", "tv_phone", first), node("row2", "list", "info_rl", ""),
                node("name2", "row2", "tv_name", "Анна Петрова"), node("number2", "row2", "tv_phone", second)))
                .getAsJsonObject();
    }

    private static String node(String id, String parent, String resource, String value) {
        return """
                {"id":"%s","parent":"%s","window_id":1,"package":"%s","resource_id":"%s:id/%s","text":"%s","visible":true}
                """.formatted(id, parent, OWNER, OWNER, resource, value);
    }
}

