package ru.voboost.voyemu;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import ru.voboost.tests.RunFiles;

/** Supplies raw ADB inputs, not installer decisions. The CLI operates only on the owned loopback slot. */
public final class AdbProbeFixture {
    private static final String PROPERTY_SCRIPT = "set -eu; for p in ro.product.board ro.board.platform ro.hardware ro.build.product_3rdparty ro.build.product ro.product.device ro.build.version.release ro.product.locale; do printf '%s=' \"$p\"; getprop \"$p\"; done\n";
    private static final String INCOMPATIBLE_PROPERTIES = "ro.product.board=msmnile\nro.board.platform=msmnile\nro.hardware=ranchu\nro.build.product_3rdparty=\nro.build.product=f0506h\nro.product.device=f0506h\nro.build.version.release=12\nro.product.locale=zh-CN\n";
    private static final SecureRandom CHALLENGES = new SecureRandom();

    public static void verify(Path binary, Path work) throws Exception {
        if (!binary.isAbsolute() || !Files.isExecutable(binary)) throw new IOException("real macOS installer executable required");
        Path home = Files.createTempDirectory(work, "probe-home-");
        try (AutoCloseable discardKeys = () -> {
            Path keys = home.resolve(".android");
            if (Files.isSymbolicLink(keys)) throw new IOException("unexpected ADB key directory link");
            Files.deleteIfExists(keys.resolve("adbkey"));
            Files.deleteIfExists(keys.resolve("adbkey.pub"));
            Files.deleteIfExists(keys);
            Files.delete(home);
        }) {
            verifyInputs(binary, work, home);
        }
    }

    private static void verifyInputs(Path binary, Path work, Path home) throws Exception {
        for (String outcome : new String[] {"no-device", "unauthorized", "unsupported", "supported"}) {
            try (var target = AdbTarget.open("")) {
                String serial = target.serial();
                if ("no-device".equals(outcome)) target.leaveTransportAbsent();
                Path out = work.resolve(outcome + ".out"), err = work.resolve(outcome + ".err");
                var builder = new ProcessBuilder(binary.toString(), "--probe-device", "--device", serial)
                        .redirectOutput(out.toFile()).redirectError(err.toFile());
                builder.environment().put("HOME", home.toString());
                builder.environment().put("VOBOOST_LOG", "error");
                var process = builder.start();
                try {
                    if ("no-device".equals(outcome)) waitFor(process);
                    else try (var peer = target.accept(10_000)) {
                        peer.setSoTimeout(15_000);
                        var input = new DataInputStream(peer.getInputStream());
                        var output = peer.getOutputStream();
                        Packet initial = expect(input, "CNXN");
                        require(initial.first() == 0x01000001 && initial.text().startsWith("host::"), "not an ADB host handshake");
                        byte[] challenge = challenge();
                        send(output, "AUTH", 1, 0, challenge);
                        Packet signature = expect(input, "AUTH");
                        require(signature.first() == 2, "ADB host did not sign the challenge");
                        String publicKey = Files.readString(home.resolve(".android/adbkey.pub"));
                        verifySignature(publicKey, challenge, signature.payload());
                        if ("unauthorized".equals(outcome)) {
                            send(output, "AUTH", 1, 0, challenge());
                            Packet approval = expect(input, "AUTH");
                            require(approval.first() == 3 && approval.text().equals(publicKey.strip()), "ADB did not request key approval");
                            require(input.read() == -1, "CLI opened a service on an unauthorized transport");
                        } else {
                            send(output, "CNXN", 0x01000001, 1 << 20,
                                    bytes("device::ro.product.name=loopback-proof;ro.product.model=OwnedPeer;features=shell_v2"));
                            Packet open = expect(input, "OPEN");
                            require("shell,v2,raw:sh -s".equals(open.text()) && open.first() > 0 && open.second() == 0,
                                    "probe opened a different service: " + open.text());
                            performPropertyRead(input, output, open.first(), "supported".equals(outcome));
                            require(input.read() == -1, "unexpected service after the read-only probe");
                        }
                        waitFor(process);
                    }
                    checkReceipt(out, err, process.exitValue(), serial, outcome);
                } finally {
                    if (process.isAlive()) {
                        process.destroyForcibly();
                        if (!process.waitFor(5, TimeUnit.SECONDS)) throw new IOException("probe child did not terminate");
                    }
                }
            }
        }
    }

    private static void checkReceipt(Path out, Path err, int exit, String serial, String outcome) throws IOException {
        require(exit == ("supported".equals(outcome) ? 0 : 1) && Files.size(out) > 0 && Files.size(out) <= 4096,
                "wrong probe result; inspect " + out + " and " + err);
        var receipt = RunFiles.read(out);
        require(receipt.get("schemaVersion").getAsInt() == 1 && serial.equals(receipt.get("deviceSerial").getAsString())
                && outcome.equals(receipt.get("status").getAsString()), "probe receipt differs: " + receipt);
        switch (outcome) {
            case "no-device" -> require(!receipt.has("adbState") && !receipt.has("compatibility"), "absence must have no device row");
            case "unauthorized" -> require("unauthorized".equals(receipt.get("adbState").getAsString())
                    && !receipt.has("compatibility"), "unauthorized transport must not run a compatibility probe");
            default -> {
                var facts = receipt.getAsJsonObject("compatibility").getAsJsonObject("facts");
                require("device".equals(receipt.get("adbState").getAsString()) && facts.has("chip")
                        && ("unsupported".equals(outcome) ? "unrecognized-value".equals(facts.getAsJsonObject("android").get("unknown").getAsString())
                            : facts.getAsJsonObject("android").has("value")), "receipt lacks OEM facts: " + receipt);
            }
        }
    }

    private static void performPropertyRead(DataInputStream input, OutputStream output, int host, boolean supported) throws IOException {
        final int peer = 17;
        send(output, "OKAY", peer, host, new byte[0]);
        var stdin = new java.io.ByteArrayOutputStream();
        byte[] script = bytes(PROPERTY_SCRIPT);
        boolean eof = false;
        byte[] pending = new byte[0];
        for (int packets = 0; packets < 8 && !eof; packets++) {
            Packet packet = expect(input, "WRTE");
            require(packet.first() == host && packet.second() == peer, "OEM probe stream identity differs");
            pending = ByteBuffer.allocate(pending.length + packet.payload().length).put(pending).put(packet.payload()).array();
            while (pending.length >= 5) {
                var frame = ByteBuffer.wrap(pending).order(ByteOrder.LITTLE_ENDIAN);
                int type = frame.get(), length = frame.getInt();
                require(!eof && ((type == 0 && length > 0 && length <= script.length) || (type == 4 && length == 0)),
                        "invalid OEM probe stdin frame: channel " + type + " length " + length);
                if (pending.length < 5 + length) break;
                stdin.write(pending, 5, length);
                pending = Arrays.copyOfRange(pending, 5 + length, pending.length);
                eof = type == 4;
            }
            send(output, "OKAY", peer, host, new byte[0]);
        }
        require(eof && pending.length == 0 && Arrays.equals(stdin.toByteArray(), script), "read-only OEM property command differs");
        byte[] stdout = frame(1, bytes(supported ? INCOMPATIBLE_PROPERTIES.replace("release=12", "release=9") : INCOMPATIBLE_PROPERTIES));
        byte[] exit = frame(3, new byte[1]);
        send(output, "WRTE", peer, host, ByteBuffer.allocate(stdout.length + exit.length).put(stdout).put(exit).array());
        Packet ack = expect(input, "OKAY");
        require(ack.first() == host && ack.second() == peer, "ADB stream acknowledgement differs");
        send(output, "CLSE", peer, host, new byte[0]);
        expect(input, "CLSE");
    }

    private static byte[] frame(int channel, byte[] data) {
        return ByteBuffer.allocate(5 + data.length).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) channel).putInt(data.length).put(data).array();
    }

    private static void verifySignature(String publicKey, byte[] challenge, byte[] signature) throws Exception {
        byte[] key = Base64.getDecoder().decode(publicKey.strip().split("\\s+", 2)[0]);
        require(key.length == 524 && signature.length == 256, "unexpected ADB RSA key or signature size");
        var raw = ByteBuffer.wrap(key).order(ByteOrder.LITTLE_ENDIAN);
        require(raw.getInt() == 64, "unexpected ADB key word count");
        byte[] modulus = Arrays.copyOfRange(key, 8, 264);
        for (int i = 0; i < 128; i++) {
            byte next = modulus[255 - i]; modulus[255 - i] = modulus[i]; modulus[i] = next;
        }
        var spec = new RSAPublicKeySpec(new BigInteger(1, modulus), BigInteger.valueOf(raw.getInt(520)));
        var rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(spec));
        byte[] prefix = HexFormat.of().parseHex("3021300906052b0e03021a05000414");
        require(Arrays.equals(rsa.doFinal(signature), ByteBuffer.allocate(prefix.length + challenge.length)
                .put(prefix).put(challenge).array()), "real ADB host signature did not authenticate the challenge");
    }

    private static byte[] challenge() { byte[] value = new byte[20]; CHALLENGES.nextBytes(value); return value; }
    private static byte[] bytes(String value) { return value.getBytes(US_ASCII); }
    private static int command(String command) { return ByteBuffer.wrap(bytes(command)).order(ByteOrder.LITTLE_ENDIAN).getInt(); }
    private static int checksum(byte[] payload) { int sum = 0; for (byte value : payload) sum += Byte.toUnsignedInt(value); return sum; }
    private record Packet(int first, int second, byte[] payload) {
        String text() {
            int length = payload.length;
            if (length > 0 && payload[length - 1] == 0) length--;
            return new String(payload, 0, length, US_ASCII);
        }
    }
    private static Packet expect(DataInputStream input, String command) throws IOException {
        int actual = Integer.reverseBytes(input.readInt()), first = Integer.reverseBytes(input.readInt()), second = Integer.reverseBytes(input.readInt());
        int size = Integer.reverseBytes(input.readInt()), checksum = Integer.reverseBytes(input.readInt()), magic = Integer.reverseBytes(input.readInt());
        require(actual == command(command) && magic == ~actual && size >= 0 && size <= 8192, "expected exact bounded ADB " + command);
        byte[] payload = input.readNBytes(size);
        require(payload.length == size && (checksum == 0 || checksum == checksum(payload)), "invalid ADB packet payload");
        return new Packet(first, second, payload);
    }
    private static void send(OutputStream output, String command, int first, int second, byte[] payload) throws IOException {
        int code = command(command);
        output.write(ByteBuffer.allocate(24 + payload.length).order(ByteOrder.LITTLE_ENDIAN).putInt(code)
                .putInt(first).putInt(second).putInt(payload.length).putInt(checksum(payload)).putInt(~code).put(payload).array());
        output.flush();
    }
    private static void waitFor(Process process) throws Exception {
        require(process.waitFor(20, TimeUnit.SECONDS), "probe child exceeded the deadline");
    }
    private static void require(boolean condition, String diagnostic) throws IOException {
        if (!condition) throw new IOException(diagnostic);
    }
    private AdbProbeFixture() {}
}

