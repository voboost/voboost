#!/usr/bin/env node
// The two unsigned adapters share the same immutable inventory and publisher.
import { lstatSync, mkdtempSync, readdirSync, renameSync } from "node:fs";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { NAMES } from "./android-artifacts.ts";
import type { OutputName } from "./android-artifacts.ts";
import { runLLVM } from "./llvm-snapshot.ts";
import { createFile, inDirectory } from "./release-io.ts";
import { exportCapture, openRelease } from "./release-units.ts";

const HOST_PATH_PREFIXES = ["/Users/", "/private/var/folders/", "/tmp/voboost-", "voboost-native-role-keys-"];
const RETIRED_MARKERS: ReadonlyArray<readonly [OutputName, string]> = [
    ["voboost-daemon", "VOBOOST_EMULATOR_DAEMON_SELINUX_SKIP_V1"],
    ["voboost-inject", "VOBOOST_EMULATOR_DAEMON_SELINUX_SKIP_V1"],
    ["voboost-install", "VOBOOST_EMULATOR_SELINUX_SKIP_V1"],
    ["voboost-uninstall", "VOBOOST_EMULATOR_UNINSTALL_SELINUX_SKIP_V1"],
    ["voboost-uninstall", "VOBOOST_EMULATOR_UNINSTALL_MOUNT_ADAPTER_V1"],
    ["voboost-restore", "VOBOOST_EMULATOR_RESTORE_SELINUX_SKIP_V1"],
];

function fail(message: string): never {
    throw new Error(`prepare-beta1-unsigned: ${message}`);
}

export function checkUnsigned(readelf: string, name: OutputName, input: Buffer): void {
    for (const prefix of HOST_PATH_PREFIXES) if (input.includes(prefix)) fail(`${name} embeds host path material`);
    if (name === "voboost.rc") return; // already required to be non-empty at capture
    if (input.length >= 80 && input.subarray(-80, -72).toString("hex") === "564f424f4f535400")
        fail(`${name} is already role-signed`);
    for (const [role, marker] of RETIRED_MARKERS)
        if (name === role && input.includes(marker)) fail(`${name} contains removed emulator profile`);
    const read = (flag: string) => runLLVM(readelf, [flag], input);
    const header = read("--file-header");
    const isStatic = name === "voboost-selinux";
    const expectedType = isStatic ? "EXEC" : "DYN";
    if (!new RegExp(`Type:\\s+${expectedType}\\s`).test(header)) fail(`${name} is not ELF type ${expectedType}`);
    const machine = name === "libimplant-armeabi-v7a.so" ? "ARM" : "AArch64";
    if (!new RegExp(`^\\s*Machine:\\s+${machine}\\s*$`, "m").test(header)) fail(`${name} has wrong ABI`);
    const program = read("--program-headers");
    if (!program.includes("GNU_RELRO")) fail(`${name} lacks GNU_RELRO`);
    if (/GNU_STACK.*RWE/.test(program)) fail(`${name} has executable stack`);
    if (/\.debug_[A-Za-z0-9_.-]+/.test(read("--sections"))) fail(`${name} contains debug sections`);
    const dynamic = read("--dynamic");
    if (isStatic) {
        if (/\bNEEDED\b/.test(dynamic)) fail(`${name} is not a static executable`);
    } else if (!/(BIND_NOW|FLAGS[^\n]*\bNOW\b|FLAGS_1[^\n]*\bNOW\b)/.test(dynamic)) fail(`${name} lacks immediate binding`);
}

function main(): void {
    const [, , destination, adapter, caller, ...names] = process.argv;
    if (!destination || (adapter !== undefined && (adapter !== "--shell" || JSON.stringify(names) !== JSON.stringify(NAMES))))
        fail("expected one output directory and the exact adapter inventory");
    const release = openRelease("accepted", exportCapture(caller));
    const readelf = join(release.environment.bin, "llvm-readelf");
    const output = resolve(destination);
    const empty = () => {
        const stat = lstatSync(output, { bigint: true, throwIfNoEntry: false });
        if (!stat) return null;
        if (!stat.isDirectory() || readdirSync(output).length) fail("expected an empty unlinked output directory");
        return `${stat.dev}:${stat.ino}`;
    };
    const before = empty();
    for (const name of NAMES) checkUnsigned(readelf, name, release.bytes[name]);
    release.recheck();
    inDirectory(dirname(output), () => {
        // No predictable temp name, recursive trap, chmod by pathname, or mv
        // into an existing directory. POSIX rename replaces only an empty dir.
        const temporary = mkdtempSync(".unsigned-");
        const owned = lstatSync(temporary, { bigint: true });
        for (const name of NAMES) createFile(resolve(temporary, name), release.bytes[name],
            name === "voboost.rc" || name.endsWith(".so") ? 0o644 : 0o755);
        release.verifyExport(temporary);
        const current = lstatSync(temporary, { bigint: true });
        if (current.dev !== owned.dev || current.ino !== owned.ino || empty() !== before) fail("output directory changed");
        renameSync(temporary, basename(output));
        const published = lstatSync(basename(output), { bigint: true });
        if (published.dev !== owned.dev || published.ino !== owned.ino) fail("published directory replaced");
        release.verifyExport(output);
    });
    if (!adapter) console.log(`prepare-beta1-unsigned: exported ${NAMES.length} flat unsigned native artifacts`);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main();
