import { basename, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { main, requireValue, ROOT } from "./lib.ts";
import { runLLVM } from "./llvm-snapshot.ts";
import { artifactDirectory, NAMES, ROLES, sources, targetDirectory } from "./android-artifacts.ts";
import { beginAudit } from "./release-units.ts";

// Every release artifact must be PIE (ET_DYN), have GNU_RELRO and a
// non-executable GNU_STACK. Dynamically linked artifacts must additionally
// bind all symbols at load time (DT_BIND_NOW / DF_BIND_NOW / DF_1_NOW).
// voboost-selinux is the one exception: it is a non-PIE static executable
// (ET_EXEC). NDK r29 bionic has no static-PIE self-relocator, and kernels
// such as the API 30 emulator's android11-5.4 do not apply the relocations
// of an interpreter-less ET_DYN image, so -static-pie SIGSEGVs during
// __libc_init before main. A relocation-free ET_EXEC runs on every
// supported kernel; it still must not depend on shared libraries.
//
// ET_DYN alone is not PIE: a shared library is ET_DYN too. An executable is
// accepted as PIE only with both the INTERP program header and the DF_1_PIE
// dynamic flag, while the shared libraries stay valid without either.
export interface ArtifactExpectation {
    path: string;
    /** Resolved inside the actual Cargo target directory instead of the project root. */
    cargoTarget?: boolean;
    kind: "pie-executable" | "shared-library" | "static-executable";
}

const ARTIFACTS: ArtifactExpectation[] = [
    { path: "target/aarch64-linux-android/release/voboost-daemon", cargoTarget: true, kind: "pie-executable" },
    { path: "target/aarch64-linux-android/release/voboost-inject", cargoTarget: true, kind: "pie-executable" },
    { path: "target/aarch64-linux-android/release/voboost-install", cargoTarget: true, kind: "pie-executable" },
    { path: "target/aarch64-linux-android/release/voboost-uninstall", cargoTarget: true, kind: "pie-executable" },
    { path: "build/restore/arm64-v8a/voboost-restore", kind: "pie-executable" },
    { path: "build/selinux/arm64-v8a/voboost-selinux", kind: "static-executable" },
    { path: "implant/libs/arm64-v8a/libimplant.so", kind: "shared-library" },
    { path: "implant/libs/armeabi-v7a/libimplant.so", kind: "shared-library" },
];

/** The real file of one expectation; Cargo artifacts follow the actual target directory. */
export function artifactFile(artifact: ArtifactExpectation): string {
    return artifact.cargoTarget ? resolve(artifactDirectory(), basename(artifact.path)) : join(ROOT, artifact.path);
}

/** The readelf output of one artifact, kept apart so the policy stays testable. */
export interface ArtifactOutputs {
    header: string;
    program: string;
    sections: string;
    dynamic: string;
}

const immediate = /(BIND_NOW|FLAGS[^\n]*\bNOW\b|FLAGS_1[^\n]*\bNOW\b)/;
const interpreter = /^\s*INTERP\b/m;
const pieFlag = /\(FLAGS_1\)[^\n]*\bPIE\b/;

/**
 * One complete program-header row, including the continuation line that carries
 * the flags; the two-space indent of a new segment ends the previous one.
 */
export function programSegment(program: string, name: string): string {
    const lines = program.split("\n");
    const start = lines.findIndex((line) => new RegExp(`^\\s{2}${name}\\b`).test(line));
    if (start < 0) return "";
    const segment = [lines[start]];
    for (const line of lines.slice(start + 1)) {
        if (!/^\s{3,}\S/.test(line)) break;
        segment.push(line);
    }
    return segment.join("\n");
}

/** Check one artifact from its readelf output alone; a missing segment or flag is a refusal. */
export function verifyArtifact(artifact: ArtifactExpectation, outputs: ArtifactOutputs): void {
    const expectedType = artifact.kind === "static-executable" ? "EXEC" : "DYN";
    requireValue(new RegExp(`Type:\\s+${expectedType}\\s`).test(outputs.header),
        `${artifact.path}: ELF type must be ${expectedType}, got ${/Type:\s+(\S+)/.exec(outputs.header)?.[1]}`);

    requireValue(/GNU_RELRO/.test(outputs.program), `${artifact.path}: GNU_RELRO segment missing`);
    const stack = programSegment(outputs.program, "GNU_STACK");
    requireValue(stack !== "", `${artifact.path}: GNU_STACK segment missing`);
    requireValue(!/\bRWE\b/.test(stack), `${artifact.path}: GNU_STACK must be non-executable, got "${stack.trim().split(/\s+/).slice(1, 8).join(" ")}"`);

    requireValue(!/\.debug_[A-Za-z0-9_.-]+/.test(outputs.sections), `${artifact.path}: release ELF contains a .debug_* section`);

    if (artifact.kind === "static-executable") {
        requireValue(!/\bNEEDED\b/.test(outputs.dynamic), `${artifact.path}: static executable must not depend on shared libraries`);
        return;
    }
    requireValue(immediate.test(outputs.dynamic), `${artifact.path}: immediate binding (BIND_NOW) required for a dynamic artifact`);
    if (artifact.kind === "pie-executable") {
        requireValue(interpreter.test(outputs.program), `${artifact.path}: PIE executable must carry the INTERP program header`);
        requireValue(pieFlag.test(outputs.dynamic), `${artifact.path}: PIE executable must carry the DF_1_PIE dynamic flag`);
    } else {
        requireValue(!interpreter.test(outputs.program), `${artifact.path}: shared library must not carry the INTERP program header`);
    }
}

function checkArtifact(readelf: string, artifact: ArtifactExpectation, input: Buffer): void {
    const read = (flag: string) => runLLVM(readelf, [flag], input);
    verifyArtifact(artifact, {
        header: read("--file-header"),
        program: read("--program-headers"),
        sections: read("--sections"),
        dynamic: read("--dynamic"),
    });
    console.log(`elf-hardening ok: ${artifact.path}`);
}

function gate(): void {
    const release = beginAudit("captured");
    const readelf = join(release.environment.bin, "llvm-readelf");
    const paths = sources(targetDirectory(), ROOT);
    const markers = new Map([
        ["voboost-install", ["VOBOOST_EMULATOR_SELINUX_SKIP_V1"]],
        ["voboost-restore", ["VOBOOST_EMULATOR_RESTORE_SELINUX_SKIP_V1"]],
        ["voboost-uninstall", ["VOBOOST_EMULATOR_UNINSTALL_SELINUX_SKIP_V1", "VOBOOST_EMULATOR_UNINSTALL_MOUNT_ADAPTER_V1"]],
    ]);
    for (const artifact of ARTIFACTS) {
        const binary = NAMES.find((name) => paths[name] === artifactFile(artifact));
        if (!binary) throw new Error(`untracked artifact: ${artifact.path}`);
        const bytes = release.bytes[binary];
        checkArtifact(readelf, artifact, bytes);
        for (const marker of markers.get(binary) ?? [])
            requireValue(!bytes.includes(marker), `${binary}: contains ${marker}`);
        if (ROLES.some((role) => role === binary)) requireValue(!bytes.includes("VOBOOST_EMULATOR_DAEMON_SELINUX_SKIP_V1"),
            `${binary}: production executable contains emulator skip profile`);
    }
    release.complete("hardened");
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main(gate, "check-elf-hardening");
