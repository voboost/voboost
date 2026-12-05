package ru.voboost.voyemu;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class AdbRelayTest {
    @Test
    void cutsOnlyTheRelayAndReconnectsToTheSameUpstream() throws Exception {
        try (var guest = AdbTarget.open("emulator-5554");
                var relay = AdbRelay.open(guest.serial());
                var independent = connect(guest.adbPort());
                var observer = guest.accept(5_000);
                var client = connect(relay.adbPort());
                var upstream = guest.accept(5_000)) {
            exchange(client, upstream, 41);
            exchange(upstream, client, 42);

            assertEquals(1, relay.disconnect());
            assertEquals(-1, client.getInputStream().read());
            assertEquals(-1, upstream.getInputStream().read());
            assertThrows(SocketTimeoutException.class, () -> relay.awaitReconnectAttempt(Duration.ofMillis(100)));
            try (var declined = connect(relay.adbPort())) {
                assertEquals(-1, declined.getInputStream().read());
            }
            relay.awaitReconnectAttempt(Duration.ofSeconds(2));
            assertThrows(SocketTimeoutException.class, () -> guest.accept(150));
            exchange(independent, observer, 43);

            relay.reconnect();
            try (var restored = connect(relay.adbPort());
                    var accepted = guest.accept(5_000)) {
                exchange(restored, accepted, 44);
                exchange(accepted, restored, 45);
            }
        }
    }

    @Test
    void preservesHalfCloseUntilTheOtherDirectionDrains() throws Exception {
        try (var guest = AdbTarget.open("emulator-5554");
                var relay = AdbRelay.open(guest.serial());
                var client = connect(relay.adbPort());
                var upstream = guest.accept(5_000)) {
            exchange(client, upstream, 46);
            client.shutdownOutput();
            assertEquals(-1, upstream.getInputStream().read());
            exchange(upstream, client, 47);
        }
    }

    private static Socket connect(int port) throws Exception {
        var socket = new Socket("127.0.0.1", port);
        socket.setSoTimeout(5_000);
        return socket;
    }

    private static void exchange(Socket writer, Socket reader, int value) throws Exception {
        byte[] bytes = {(byte) value, 0, (byte) -1};
        writer.getOutputStream().write(bytes);
        assertArrayEquals(bytes, reader.getInputStream().readNBytes(bytes.length));
    }
}
