import assert from "node:assert/strict";
import { resolve } from "node:path";
import { test } from "node:test";

import { ROOT } from "./lib.ts";
import { RELEASE } from "./check-elf-imports.ts";
import { artifactFile, programSegment, verifyArtifact } from "./check-elf-hardening.ts";
import type { ArtifactExpectation, ArtifactOutputs } from "./check-elf-hardening.ts";

// Synthetic readelf output only: the real binaries are inspected by the gate
// with the NDK r29 tools, this file only pins the decision rules.
const header = (type = "DYN (Position-Independent Executable file)") =>
    `ELF Header:\n  Type:                              ${type}\n`;

const program = (interp = true, stack = "RW") =>
    "Program Headers:\n" +
    "  Type           Offset             VirtAddr           PhysAddr\n                 FileSiz            MemSiz              Flags  Align\n" +
    "  GNU_RELRO      0x0000000000012d40 0x0000000000012d40 0x0000000000012d40\n                 0x00000000000002c0 0x00000000000002c0  RW     0x10\n" +
    (interp ? "  INTERP         0x00000000000002e8 0x00000000000002e8 0x00000000000002e8\n                 0x0000000000000015 0x0000000000000015  R      0x1\n      [Requesting program interpreter: /system/bin/linker64]\n" : "") +
    `  GNU_STACK      0x0000000000000000 0x0000000000000000 0x0000000000000000\n                 0x0000000000000000 0x0000000000000000  ${stack}     0x10\n`;

const dynamic = (now = true, pie = true) =>
    "Dynamic section at offset 0x3d8 contains 4 entries:\n  Tag                Type                 Name/Value\n" +
    " 0x0000000000000001 (NEEDED)             Shared library: [libc.so]\n" +
    ` 0x000000000000001e (FLAGS)              ${now ? "BIND_NOW" : "0x0"}\n` +
    ` 0x000000006ffffffb (FLAGS_1)            Flags: ${pie ? "PIE" : "NONE"}\n` +
    " 0x0000000000000000 (NULL)               0x0\n";

const outputs = (overrides: Partial<ArtifactOutputs> = {}): ArtifactOutputs => ({
    header: header(),
    program: program(),
    sections: "Section Headers:\n  [ 1] .text             PROGBITS        0000000000012000\n",
    dynamic: dynamic(),
    ...overrides,
});

const executable: ArtifactExpectation = { path: "target/aarch64-linux-android/release/voboost-daemon", cargoTarget: true, kind: "pie-executable" };
const library: ArtifactExpectation = { path: "implant/libs/arm64-v8a/libimplant.so", kind: "shared-library" };
const staticExecutable: ArtifactExpectation = { path: "build/selinux/arm64-v8a/voboost-selinux", kind: "static-executable" };

test("an executable is PIE through INTERP and DF_1_PIE, and a missing segment is refused", () => {
    verifyArtifact(executable, outputs());
    assert.throws(() => verifyArtifact(executable, outputs({ program: program(false) })), /INTERP program header/u);
    assert.throws(() => verifyArtifact(executable, outputs({ dynamic: dynamic(true, false) })), /DF_1_PIE/u);
    assert.throws(() => verifyArtifact(executable, outputs({ header: header("EXEC (Executable file)") })), /ELF type must be DYN/u);
    assert.throws(() => verifyArtifact(executable, outputs({ program: program(true, "RWE") })), /GNU_STACK must be non-executable/u);
    assert.throws(() => verifyArtifact(executable, outputs({ program: program().replace(/  GNU_RELRO[\s\S]*?0x10\n/u, "") })), /GNU_RELRO segment missing/u);
    assert.throws(() => verifyArtifact(executable, outputs({ program: program().replace(/  GNU_STACK[\s\S]*?0x10\n/u, "") })), /GNU_STACK segment missing/u);
    assert.throws(() => verifyArtifact(executable, outputs({ sections: "  [12] .debug_info       PROGBITS\n" })), /\.debug_\* section/u);
    assert.throws(() => verifyArtifact(executable, outputs({ dynamic: dynamic(false) })), /immediate binding/u);
});

test("shared libraries stay ET_DYN without an interpreter and are not required to be PIE", () => {
    verifyArtifact(library, outputs({ program: program(false) }));
    assert.throws(() => verifyArtifact(library, outputs({ program: program(true) })), /shared library must not carry the INTERP/u);
    assert.throws(() => verifyArtifact(library, outputs({ program: program(false), dynamic: dynamic(false) })), /immediate binding/u);
});

test("the static executable stays ET_EXEC without shared-library dependencies", () => {
    verifyArtifact(staticExecutable, outputs({ header: header("EXEC (Executable file)"), program: program(false), dynamic: "" }));
    assert.throws(() => verifyArtifact(staticExecutable, outputs({ header: header("EXEC (Executable file)"), dynamic: dynamic() })), /must not depend on shared libraries/u);
    assert.throws(() => verifyArtifact(staticExecutable, outputs({ header: header("DYN (Shared object file)") })), /ELF type must be EXEC/u);
});

test("the GNU_STACK flags are read from the whole segment, not its first line", () => {
    const segment = programSegment(program(true, "RWE"), "GNU_STACK");
    assert.match(segment, /RWE/u);
    assert.doesNotMatch(programSegment(program(), "GNU_STACK"), /RWE/u);
    assert.equal(programSegment(program(), "GNU_PROPERTY"), "");
});

test("cargo artifacts follow CARGO_TARGET_DIR while project artifacts stay at the root", () => {
    const previous = process.env.CARGO_TARGET_DIR;
    try {
        process.env.CARGO_TARGET_DIR = "relative-build";
        assert.equal(artifactFile(executable), resolve(ROOT, "relative-build", RELEASE, "voboost-daemon"));
        assert.equal(artifactFile(library), resolve(ROOT, library.path));
        assert.equal(artifactFile(staticExecutable), resolve(ROOT, staticExecutable.path));
    } finally {
        if (previous === undefined) delete process.env.CARGO_TARGET_DIR;
        else process.env.CARGO_TARGET_DIR = previous;
    }
});
