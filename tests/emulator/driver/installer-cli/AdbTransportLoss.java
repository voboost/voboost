package ru.voboost.tests.installer.cli;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import ru.voboost.tests.ProductRun;
import ru.voboost.tests.installer.cli.InstallerDriver.BootData;

/** Independent Android evidence for a cut before the operation can reach its next boot. */
final class AdbTransportLoss {
    enum Kind {
        INSTALL(ProductRun.Kind.INSTALL, "install", "Preparing the application and connecting Voboost to vehicle settings"),
        UNINSTALL(ProductRun.Kind.UNINSTALL, "uninstall", "Stopping Voboost in vehicle applications"),
        UPDATE(ProductRun.Kind.UPDATE, "update", "Preparing updated startup files and SELinux permissions");

        final ProductRun.Kind operation;
        final String command;
        final String signal;

        Kind(ProductRun.Kind operation, String command, String signal) {
            this.operation = operation;
            this.command = command;
            this.signal = signal;
        }
    }

    record Boundary(String boot, String transaction, long sequence, Path evidence) {}

    private AdbTransportLoss() {}

    static Boundary admit(Kind kind, BootData initial, BootData observed, String manifest) throws IOException {
        Boundary boundary = boundary(kind, observed, Set.of("running"));
        long reboot = number(observed.operation(), "rebootCount");
        boolean expectedBoot = kind == Kind.INSTALL
                ? reboot == 1 && !initial.id().equals(boundary.boot()) && manifest.equals(boundary.transaction())
                : reboot == 0 && initial.id().equals(boundary.boot())
                        && !boundary.transaction().equals(text(initial.operation(), "transactionId"));
        if (!expectedBoot) throw new IOException("ADB cut has no new admitted operation in the required boot");
        return boundary;
    }

    static Boundary installBoundary(BootData initial, BootData observed, String manifest) throws IOException {
        JsonObject report = observed.operation();
        boolean originalBoot = initial.id().equals(observed.id());
        if (report.size() == 0 || (originalBoot && initial.operation().equals(report))) return null;
        String outcome = text(report, "outcome");
        if (!"install".equals(text(report, "operation")) || !manifest.equals(text(report, "transactionId"))
                || !Set.of("running", "reboot-required").contains(outcome)) {
            throw new IOException("GUI install transport cut lost its nonterminal transaction");
        }
        if (initial.id().equals(text(report, "bootId"))) return null;
        if (!observed.enforcing() && "running".equals(outcome) && number(report, "rebootCount") == 1
                && observed.id().equals(text(report, "bootId"))) return null;
        return admit(Kind.INSTALL, initial, observed, manifest);
    }

    static Boundary during(Kind kind, Boundary admitted, BootData observed) throws IOException {
        Boundary boundary = boundary(kind, observed, Set.of("running", "reboot-required"));
        if (!admitted.boot().equals(boundary.boot()) || !admitted.transaction().equals(boundary.transaction())
                || admitted.sequence() > boundary.sequence()) {
            throw new IOException("ADB cut crossed its admitted transaction, boot or status sequence");
        }
        return boundary;
    }

    private static Boundary boundary(Kind kind, BootData observed, Set<String> outcomes) throws IOException {
        JsonObject report = observed.operation();
        String transaction = text(report, "transactionId");
        long sequence = number(report, "statusSequence");
        boolean ready = observed.complete() || kind == Kind.INSTALL;
        if (!ready || !observed.enforcing() || !observed.id().equals(text(report, "bootId"))
                || !kind.command.equals(text(report, "operation")) || !transaction.matches("[0-9a-f]{64}")
                || !outcomes.contains(text(report, "outcome")) || sequence < 1
                || number(report, "rebootCount") < 0) {
            throw new IOException("ADB cut requires a nonterminal operation from the expected Enforcing boot");
        }
        return new Boundary(observed.id(), transaction, sequence, observed.evidence());
    }

    private static String text(JsonObject value, String key) {
        JsonElement field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
                ? field.getAsString() : "";
    }

    private static long number(JsonObject value, String key) {
        JsonElement field = value.get(key);
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isNumber()
                && field.getAsString().matches("[0-9]{1,12}") ? field.getAsLong() : -1;
    }
}
