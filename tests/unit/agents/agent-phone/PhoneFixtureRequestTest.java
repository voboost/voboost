package ru.voboost.voyemu;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import voyemu.journal.Journal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PhoneFixtureRequestTest {
    @TempDir Path directory;
    private final VoyemuClient client = new VoyemuClient((request, timeout) -> {
        throw new AssertionError("unreserved transport forbidden");
    });
    private final VoyemuClient.Session owner = new VoyemuClient.Session("a".repeat(32), "b".repeat(32));

    @Test
    void usesFreshDistinctSyntheticContactsForEachPhase() {
        var names = new HashSet<String>();
        var numbers = new HashSet<String>();
        for (var fixture : VoyemuClient.PhoneFixture.values()) {
            var attempt = client.configurePhone("configure", "profile", owner, fixture);
            assertEquals("multimedia.phone.configure", attempt.op());
            var request = JsonParser.parseString(attempt.json()).getAsJsonObject();
            var payload = request.getAsJsonObject("payload");
            assertEquals(Set.of("contacts"), payload.keySet());
            var contacts = payload.getAsJsonArray("contacts");
            assertEquals(2, contacts.size());
            for (var value : contacts) {
                var item = value.getAsJsonObject();
                assertTrue(names.add(item.get("name").getAsString()));
                String number = item.get("number").getAsString();
                assertTrue(number.matches("\\+7000000000[1-8]"));
                assertTrue(numbers.add(number));
            }
        }
        assertEquals(8, names.size());
    }

    @Test
    void requiresOwnerAndAdmittedMutationForEveryStimulus() {
        var reader = VoyemuClient.Session.attached(owner.id());
        assertThrows(IllegalStateException.class,
                () -> client.configurePhone("configure", "profile", reader, VoyemuClient.PhoneFixture.STOCK_BEFORE));
        assertThrows(IllegalStateException.class, () -> client.connectPhone("connect", "profile", reader));
        assertThrows(IllegalStateException.class, () -> client.disconnectPhone("disconnect", "profile", reader));
        assertThrows(IllegalStateException.class, () -> client.incomingPhone("incoming", "profile", reader, VoyemuClient.PhoneFixture.ENABLED));
        assertThrows(IllegalStateException.class, () -> client.hangupPhone("hangup", "profile", reader));
        var connect = client.connectPhone("connect", "profile", owner);
        var disconnect = client.disconnectPhone("disconnect", "profile", owner);
        assertEquals("multimedia.phone.connect", connect.op());
        assertEquals("multimedia.phone.disconnect", disconnect.op());
        var hangup = client.hangupPhone("hangup", "profile", owner);
        assertEquals("multimedia.phone.hangup", hangup.op());
        for (var attempt : List.of(connect, disconnect, hangup)) {
            assertFalse(JsonParser.parseString(attempt.json()).getAsJsonObject().has("payload"));
            assertThrows(IllegalStateException.class, () -> client.execute(attempt, Duration.ofSeconds(1)));
        }
        var incoming = client.incomingPhone("incoming", "profile", owner, VoyemuClient.PhoneFixture.ENABLED);
        assertEquals("multimedia.phone.incoming", incoming.op());
        var payload = JsonParser.parseString(incoming.json()).getAsJsonObject().getAsJsonObject("payload");
        assertEquals(Set.of("number"), payload.keySet());
        assertEquals("+70000000003", payload.get("number").getAsString());
        assertThrows(IllegalStateException.class, () -> client.execute(incoming, Duration.ofSeconds(1)));
    }

    @Test
    void cyrillicCallerUsesItsOwnAdmittedContact() throws Exception {
        var fixture = VoyemuClient.PhoneFixture.CYRILLIC_CALL;
        var incoming = client.incomingPhone("c".repeat(32), "profile", owner, fixture);
        assertEquals(fixture.contacts().get(0).number(), JsonParser.parseString(incoming.json())
                .getAsJsonObject().getAsJsonObject("payload").get("number").getAsString());
        assertThrows(IllegalArgumentException.class, () ->
                client.incomingPhone("stock", "profile", owner, VoyemuClient.PhoneFixture.STOCK_BEFORE));
        String scope = "session:" + owner.id(), identity = "/prepared-machine";
        try (Journal journal = Journal.open(Files.createDirectory(directory.resolve("cyrillic-caller")))) {
            journal.reserve(scope, identity, incoming.requestId(), incoming.json().getBytes(StandardCharsets.UTF_8));
            assertEquals(incoming.json(), client.reserved(journal, scope, identity).json());
        }
    }

    @Test
    void retainedIncomingStimulusCannotChangeTheSyntheticNumber() throws Exception {
        var original = client.incomingPhone("c".repeat(32), "profile", owner, VoyemuClient.PhoneFixture.ENABLED);
        String scope = "session:" + owner.id(), identity = "/prepared-machine";
        try (Journal journal = Journal.open(Files.createDirectory(directory.resolve("incoming")))) {
            journal.reserve(scope, identity, original.requestId(), original.json().getBytes(StandardCharsets.UTF_8));
            var retained = client.reserved(journal, scope, identity);
            assertEquals(original.json(), retained.json());
            assertEquals(VoyemuClient.State.UNKNOWN,
                    client.executeReserved(retained, Duration.ofSeconds(1), journal, identity).state());
        }
        var changed = JsonParser.parseString(original.json()).getAsJsonObject();
        changed.getAsJsonObject("payload").addProperty("number", "+70000000009");
        try (Journal journal = Journal.open(Files.createDirectory(directory.resolve("other-number")))) {
            journal.reserve(scope, identity, original.requestId(), changed.toString().getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class, () -> client.reserved(journal, scope, identity));
        }
    }

    @Test
    void retainedFixtureCanBeLookedUpButCannotDispatchOrChangeContacts() throws Exception {
        var configure = client.configurePhone("c".repeat(32), "profile", owner, VoyemuClient.PhoneFixture.ENABLED);
        String identity = "/prepared-machine", scope = "session:" + owner.id();
        Path original = Files.createDirectory(directory.resolve("original"));
        try (Journal journal = Journal.open(original)) {
            journal.reserve(scope, identity, configure.requestId(), configure.json().getBytes(StandardCharsets.UTF_8));
            var retained = client.reserved(journal, scope, identity);
            assertEquals(configure.json(), retained.json());
            assertEquals(VoyemuClient.State.UNKNOWN,
                    client.executeReserved(retained, Duration.ofSeconds(1), journal, identity).state());
            assertFalse(Files.exists(original.resolve("dispatch")));
        }
        Path altered = Files.createDirectory(directory.resolve("altered"));
        var other = JsonParser.parseString(configure.json()).getAsJsonObject();
        other.getAsJsonObject("payload").getAsJsonArray("contacts").get(0).getAsJsonObject()
                .addProperty("number", "+70000000009");
        try (Journal journal = Journal.open(altered)) {
            journal.reserve(scope, identity, configure.requestId(), other.toString().getBytes(StandardCharsets.UTF_8));
            assertThrows(IOException.class, () -> client.reserved(journal, scope, identity));
        }
    }

    @Test
    void admitsOnlyCorrelatedSyntheticReceiptsWithoutVisibleEffectClaims() throws Exception {
        var receipt = JsonParser.parseString("""
                {"schema":1,"synthetic":true,"visible_effect_verified":false,"session_id":"%s",
                  "boot_id":"e780aa14-21e8-4210-910c-b426a68b7570","provider_pid":91,"sequence":4,"data":{"ok":true}}
                """.formatted(owner.id())).getAsJsonObject();
        OwnedSession.phoneReceipt(receipt, owner);

        var foreign = receipt.deepCopy();
        foreign.addProperty("session_id", "f".repeat(32));
        assertThrows(IOException.class, () -> OwnedSession.phoneReceipt(foreign, owner));

        var invalidSequence = receipt.deepCopy();
        invalidSequence.addProperty("sequence", "4");
        assertThrows(IOException.class, () -> OwnedSession.phoneReceipt(invalidSequence, owner));

        var overstated = receipt.deepCopy();
        overstated.addProperty("visible_effect_verified", true);
        assertThrows(IOException.class, () -> OwnedSession.phoneReceipt(overstated, owner));
    }
}

