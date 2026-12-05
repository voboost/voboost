package ru.voboost.voyemu;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Test-owned IPv4 loopback path to one explicitly selected emulator's ADB port. */
public final class AdbRelay implements AutoCloseable {
    private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);

    private final AdbTarget endpoint;
    private final InetSocketAddress upstream;
    private final ExecutorService pumps = Executors.newFixedThreadPool(2);
    private final Thread listener;
    private boolean online = true;
    private boolean closed;
    private boolean reconnectAttempted;
    private IOException listenerFailure;
    private Connection active;

    public static AdbRelay open(String ownedSerial) throws IOException {
        AdbTarget.validateSerial(ownedSerial);
        return new AdbRelay(AdbTarget.open(ownedSerial),
                new InetSocketAddress("127.0.0.1", Integer.parseInt(ownedSerial.substring(9)) + 1));
    }

    private AdbRelay(AdbTarget endpoint, InetSocketAddress upstream) {
        this.endpoint = endpoint;
        this.upstream = upstream;
        listener = new Thread(this::accept, "installer-adb-relay");
        listener.start();
    }

    public String serial() { return endpoint.serial(); }

    int adbPort() { return endpoint.adbPort(); }

    public synchronized int disconnect() throws IOException {
        requireOpen();
        if (!online) throw new IOException("ADB relay is already disconnected");
        online = false;
        reconnectAttempted = false;
        if (active == null) return 0;
        retire(active);
        return 1;
    }

    public synchronized void reconnect() throws IOException {
        requireOpen();
        online = true;
        notifyAll();
    }

    public synchronized void awaitReconnectAttempt(Duration timeout) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            requireOpen();
            if (online) throw new IOException("ADB relay is not disconnected");
            if (reconnectAttempted) return;
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new SocketTimeoutException("no ADB connection attempted during the cut");
            TimeUnit.NANOSECONDS.timedWait(this, remaining);
        }
    }

    private void requireOpen() throws IOException {
        if (closed) throw new IOException("ADB relay closed");
        if (listenerFailure != null) throw new IOException("ADB relay listener failed", listenerFailure);
    }

    private void accept() {
        try {
            while (true) forward(endpoint.accept(0));
        } catch (IOException failure) {
            synchronized (this) {
                if (!closed) listenerFailure = failure;
                notifyAll();
            }
        }
    }

    private void forward(Socket client) throws IOException {
        Connection connection;
        synchronized (this) {
            if (closed || !online || active != null) {
                client.close();
                if (!closed && !online) {
                    reconnectAttempted = true;
                    notifyAll();
                }
                return;
            }
            connection = new Connection(client, new Socket(), new AtomicInteger(2));
            active = connection;
        }
        try {
            connection.guest().connect(upstream, 500);
            synchronized (this) {
                if (active != connection) return;
                pumps.execute(() -> transfer(connection, connection.client(), connection.guest()));
                pumps.execute(() -> transfer(connection, connection.guest(), connection.client()));
            }
        } catch (IOException disconnected) {
            synchronized (this) {
                retire(connection);
            }
        }
    }

    private void transfer(Connection connection, Socket source, Socket target) {
        boolean complete = false;
        try {
            source.getInputStream().transferTo(target.getOutputStream());
            target.shutdownOutput();
            complete = true;
        } catch (IOException disconnected) {
            // Socket closure interrupts both directions during a cut.
        } finally {
            if (!complete || connection.directions().decrementAndGet() == 0) {
                synchronized (this) {
                    try {
                        retire(connection);
                    } catch (IOException failure) {
                        if (!closed) listenerFailure = failure;
                    }
                }
            }
        }
    }

    private void retire(Connection connection) throws IOException {
        if (active != connection) return;
        active = null;
        try (var client = connection.client(); var guest = connection.guest()) {
            // Close both sockets even when one close reports an I/O error.
        }
    }

    @Override public void close() throws IOException, InterruptedException {
        try {
            synchronized (this) {
                if (closed) return;
                closed = true;
                notifyAll();
                try (endpoint) {
                    if (active != null) retire(active);
                }
            }
        } finally {
            pumps.shutdownNow();
            listener.join(SHUTDOWN_TIMEOUT.toMillis());
            if (listener.isAlive() || !pumps.awaitTermination(SHUTDOWN_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new IOException("ADB relay workers did not stop");
            }
        }
    }

    private record Connection(Socket client, Socket guest, AtomicInteger directions) {}
}
