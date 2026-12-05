package ru.voboost.voyemu;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;

/** Reserves an unused loopback target and observes one connection attempt without serving ADB. */
public final class AdbTarget implements AutoCloseable {
    private final ServerSocket console;
    private final ServerSocket transport;

    private AdbTarget(ServerSocket console, ServerSocket transport) {
        this.console = console;
        this.transport = transport;
    }

    public static final class Unavailable extends IOException {
        private static final long serialVersionUID = 1L;

        private Unavailable() {
            super("unused loopback console and ADB ports are unavailable");
        }
    }

    public static void validateSerial(String serial) throws IOException {
        if (serial == null || !serial.matches("emulator-[1-9][0-9]{0,4}")) {
            throw new IOException("owned emulator target required");
        }
        int port = Integer.parseInt(serial.substring(9));
        if (port < 1024 || port > 65534 || port % 2 != 0) {
            throw new IOException("canonical emulator target required");
        }
    }

    public static AdbTarget open(String ownedSerial) throws IOException {
        InetAddress loopback = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        for (int attempt = 0; attempt < 32; attempt++) {
            int port = 2 * ThreadLocalRandom.current().nextInt(24576, 32768);
            if (ownedSerial.equals("emulator-" + port)) continue;
            ServerSocket console;
            try {
                console = new ServerSocket(port, 1, loopback);
            } catch (BindException inUse) {
                continue;
            }
            try {
                return new AdbTarget(console, new ServerSocket(port + 1, 1, loopback));
            } catch (IOException | RuntimeException failure) {
                try {
                    console.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                    throw failure;
                }
                if (!(failure instanceof BindException)) throw failure;
            }
        }
        throw new Unavailable();
    }

    public String serial() { return "emulator-" + console.getLocalPort(); }

    public int adbPort() { return transport.getLocalPort(); }

    Socket accept(int timeoutMillis) throws IOException {
        transport.setSoTimeout(timeoutMillis);
        return transport.accept();
    }

    /** Keep the console slot reserved but leave its exact raw ADB port without a listener. */
    void leaveTransportAbsent() throws IOException {
        transport.close();
    }

    public void requireConnectionAttempt() throws IOException {
        try (var peer = accept(15_000)) {
            peer.setSoTimeout(5_000);
            if (!transport.getInetAddress().equals(peer.getInetAddress())
                    || !Arrays.equals(peer.getInputStream().readNBytes(4), new byte[] {'C', 'N', 'X', 'N'})) {
                throw new IOException("the reserved ADB endpoint did not receive an IPv4 loopback CNXN");
            }
            // Send no reply. The target can never become an authorized device or run a command.
        } catch (SocketTimeoutException timeout) {
            throw new IOException("packaged installer did not initiate ADB on the explicitly selected loopback endpoint", timeout);
        }
    }

    @Override public void close() throws IOException {
        try (console; transport) {
            // Release both owned ports, including when a scenario fails.
        }
    }
}
