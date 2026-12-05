package ru.voboost.voyemu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import ru.voboost.tests.RunFiles;
import ru.voboost.tests.delivery.DeliveryLayout;

/**
 * The machine identity Voyemu binds a session to: the canonical seed directory and the SHA-256 of its
 * {@code runtime.json}. Voyemu reports that digest as {@code machine_manifest_sha256} in the {@code session.start}
 * receipt and in {@code session.status}, and refuses to mix a session with another digest.
 *
 * <p>A different digest proves only that the manifest at the path changed. Voyemu also changes it when it rebinds
 * the host configuration of a moved machine or refreshes its observer while the writable disks stay. The digest
 * therefore tells two instances apart; it never proves that one of them was rebuilt.
 */
public record MachineInstance(Path seed, String manifestSha256) {
    /** Voyemu reads at most 128 KiB of the manifest. */
    private static final int MANIFEST_BOUND = 128 * 1024;

    public MachineInstance {
        if (!seed.isAbsolute() || !digest(manifestSha256))
            throw new IllegalArgumentException("canonical seed and manifest digest required");
    }

    /** True for the lowercase SHA-256 text Voyemu reports as a manifest digest. */
    public static boolean digest(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    /** The instance at {@code machine} now, hashed from the same manifest bytes Voyemu hashes. */
    public static MachineInstance current(Path machine) throws IOException {
        Path seed = machine.toRealPath();
        Path manifest = seed.resolve("runtime.json");
        if (!Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS) || Files.size(manifest) > MANIFEST_BOUND)
            throw new IOException("prepared machine manifest required: " + manifest);
        byte[] bytes = Files.readAllBytes(manifest);
        if (bytes.length > MANIFEST_BOUND) throw new IOException("prepared machine manifest exceeds bound");
        JsonObject runtime = RunFiles.parse(new String(bytes, StandardCharsets.UTF_8));
        if (!firstSchema(runtime) || !"portable-guest-runtime".equals(string(runtime, "kind"))
                || string(runtime, "profile") == null)
            throw new IOException("prepared machine manifest differs: " + manifest);
        return new MachineInstance(seed, sha256(bytes));
    }

    private static boolean firstSchema(JsonObject runtime) {
        JsonElement field = runtime.get("schema");
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isNumber()
                && "1".equals(field.getAsString());
    }

    private static String string(JsonObject value, String key) {
        JsonElement field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : null;
    }

    private static String sha256(byte[] bytes) throws IOException {
        try {
            return DeliveryLayout.sha256Hex(bytes);
        } catch (IOException | RuntimeException failure) {
            throw failure;
        } catch (Exception unavailable) {
            throw new IOException("SHA-256 unavailable", unavailable);
        }
    }
}
