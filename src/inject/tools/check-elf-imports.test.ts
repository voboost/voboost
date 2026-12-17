import { fixtureNdk } from "./fixture-ndk.ts";
import assert from "node:assert/strict";
import { copyFileSync, linkSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, relative, resolve } from "node:path";
import { test } from "node:test";

import { execFileSync, spawnSync } from "node:child_process";
import { NAMES, RESTORE, sources } from "./android-artifacts.ts";
import { hostRecords, fixture, tree, treeText } from "./cargo-fixture.ts";
import { buildProfile } from "./test-no-network-client.ts";
import { Blocked, ROOT, HOSTS, REVIEWED_FROM, NDK_REVISION, ndkBin } from "./lib.ts";
import {
    RELEASE, ROLES, artifact, artifactDirectory, assertPieExecutable, compare, observeImports,
    parseDynamicSymbols, parseFileHeader, parseNeeded, parsePltCalls, parsePltIdentity, symbolRows, targetDirectory, versionedRows,
} from "./check-elf-imports.ts";
import type { ImportProfile, RoleProfile } from "./check-elf-imports.ts";

// Synthetic NDK r29 observations, not evidence about shipped binaries.
const header = (
    type = "DYN (Position-Independent Executable file)",
    machine = "AArch64",
    class_ = "ELF64",
    data = "2's complement, little endian",
) => `ELF Header:\n  Magic:   7f 45 4c 46 02 01 01 00 00 00 00 00 00 00 00 00\n  Class:                             ${class_}\n  Data:                              ${data}\n  Type:                              ${type}\n  Machine:                          ${machine}\n`;

const program = (interp = true, stack = "RW") =>
    "Elf file type is DYN (Position-Independent Executable file)\nEntry point 0x1a000\nThere are 9 program headers, starting at offset 64\n\nProgram Headers:\n" +
    "  Type           Offset             VirtAddr           PhysAddr\n                 FileSiz            MemSiz              Flags  Align\n" +
    "  GNU_RELRO      0x0000000000012d40 0x0000000000012d40 0x0000000000012d40\n                 0x00000000000002c0 0x00000000000002c0  RW     0x10\n" +
    (interp ? "  INTERP         0x00000000000002e8 0x00000000000002e8 0x00000000000002e8\n                 0x0000000000000015 0x0000000000000015  R      0x1\n      [Requesting program interpreter: /system/bin/linker64]\n" : "") +
    `  GNU_STACK      0x0000000000000000 0x0000000000000000 0x0000000000000000\n                 0x0000000000000000 0x0000000000000000  ${stack}     0x10\n`;

const dynamic = (pie = true) =>
    "Dynamic section at offset 0x3d8 contains 5 entries:\n  Tag                Type                 Name/Value\n" +
    " 0x0000000000000001 (NEEDED)             Shared library: [liblog.so]\n 0x0000000000000001 (NEEDED)             Shared library: [libc.so]\n" +
    ` 0x000000000000001e (FLAGS)              BIND_NOW\n 0x000000006ffffffb (FLAGS_1)            Flags: ${pie ? "PIE" : "NONE"}\n 0x0000000000000000 (NULL)               0x0\n`;

const SYMBOLS = "Symbol table '.dynsym' contains 5 entries:\n   Num:    Value          Size Type    Bind   Vis       Ndx Name\n     0: 0000000000000000     0 NOTYPE  LOCAL  DEFAULT   UND \n     1: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND __errno@LIBC\n     2: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND connect@LIBC\n     3: 0000000000000000     0 NOTYPE  WEAK   DEFAULT   UND __cxa_thread_atexit_impl\n     4: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND socket@LIBC\n";

test("LLVM VERSYM distinguishes providers with the same version name and rejects drift", () => {
    const listing = `Version symbols section '.gnu.version' contains 5 entries:
 Addr: 0000000000000e80  Offset: 0x000e80  Link: 3 (.dynsym)
  000:   0 (*local*)       2 (LIBC)          3 (LIBC)          1 (*global*)
  004:   2 (LIBC)`;
    const rows = symbolRows(SYMBOLS);
    assert.deepEqual(versionedRows(rows, listing).map(row => row.versionIndex), [2, 3, null, 2]);
    for (const bad of [listing.replace("004:", "005:"), listing.replace("LIBC", "LIBM"),
        listing.replace("1 (*global*)", "2 (*global*)"), listing.split("\n").slice(0, -1).join("\n")])
        assert.throws(() => versionedRows(rows, bad));
    assert.throws(() => versionedRows(symbolRows(SYMBOLS.replace("connect@LIBC", "connect@LIBC (2)")), listing));
});

const disassembly = () =>
    " Disassembly of section .plt:\n\n" +
    " 0000000000011000 <connect@plt>:\n  11000:\t90000190 \tadrp\tx16, 0x11000 <connect@plt>\n  11004:\tf9400260 \tldr\tx17, [x16, #0x18]\n  11008:\t91008210 \tadd\tx16, x16, #0x20\n  1100c:\td61f0220 \tbr\tx17\n" +
    " 0000000000011010 <socket@plt>:\n  11010:\t90000190 \tadrp\tx16, 0x11010 <socket@plt>\n  11014:\tf9400260 \tldr\tx17, [x16, #0x18]\n  11018:\t91008210 \tadd\tx16, x16, #0x20\n  1101c:\td61f0220 \tbr\tx17\n" +
    " Disassembly of section .text:\n\n" +
    " 0000000000012000 <main>:\n  12000:\t97ffff9a \tbl\t0x11000 <connect@plt>\n  12004:\t97ffff9e \tbl\t0x11010 <socket@plt>\n  12008:\t97ffff9a \tbl\t0x11000 <connect@plt>\n";

function profile(text: string): ImportProfile {
    return {
        needed: parseNeeded(dynamic()),
        bindings: parseDynamicSymbols(SYMBOLS).filter(item => item.version).map(({ name }) => ({ name, versionIndex: 2, provider: "libc.so" })),
        undefined: parseDynamicSymbols(SYMBOLS),
        pltCalls: parsePltCalls(text),
        pltSites: parsePltIdentity(text),
    };
}
const reviewed = (value: ImportProfile): RoleProfile => ({ ...structuredClone(value), role: "voboost-daemon", reviewed: true, reviewedFrom: "synthetic fixture" });

test("an executable is PIE only with INTERP and DF_1_PIE, and a foreign ABI is refused", () => {
    assertPieExecutable(parseFileHeader(header()), program(), dynamic());
    assert.throws(() => assertPieExecutable(parseFileHeader(header("EXEC (Executable file)")), program(), dynamic()), /not PIE/u);
    assert.throws(() => assertPieExecutable(parseFileHeader(header(undefined, "Advanced Micro Devices X86-64")), program(), dynamic()), /ABI is ELF64\/Advanced Micro Devices X86-64/u);
    assert.throws(() => assertPieExecutable(parseFileHeader(header(undefined, undefined, "ELF32")), program(), dynamic()), /ABI/u);
    assert.throws(() => assertPieExecutable(parseFileHeader(header(undefined, undefined, undefined, "2's complement, big endian")), program(), dynamic()), /ABI/u);
    assert.throws(() => assertPieExecutable(parseFileHeader(header()), program(false), dynamic()), /INTERP program header/u);
    assert.throws(() => assertPieExecutable(parseFileHeader(header()), program(), dynamic(false)), /DF_1_PIE/u);
});

test("the complete PLT identity is parsed and a partial or moved listing is refused", () => {
    const identity = parsePltIdentity(disassembly());
    assert.deepEqual(identity.stubs, [{ name: "connect", address: "11000" }, { name: "socket", address: "11010" }]);
    assert.deepEqual(identity.calls, [
        { name: "connect", site: "12000", target: "11000", opcode: "bl" },
        { name: "socket", site: "12004", target: "11010", opcode: "bl" },
        { name: "connect", site: "12008", target: "11000", opcode: "bl" },
    ]);
    assert.deepEqual(parsePltCalls(disassembly()), { connect: 2, socket: 1 });
    // A referenced stub that is not disassembled is a partial listing, never a smaller profile.
    assert.throws(() => parsePltIdentity(disassembly().replace(" 0000000000011010 <socket@plt>:\n", "")), /referenced but not disassembled; the listing is partial/u);
    // A call into another address than the named stub is a moved position.
    assert.throws(() => parsePltIdentity(disassembly().replace("12004:\t97ffff9e \tbl\t0x11010 <socket@plt>", "12004:\t97ffff9e \tbl\t0x11000 <socket@plt>")), /targets 0x11000, not the stub at 0x11010/u);
    assert.throws(() => parsePltIdentity("nothing"), /no PLT stub/u);
    assert.throws(() => parsePltIdentity(" 0000000000011000 <connect@plt>:\n"), /no direct PLT call/u);
});

test("the same number of transfers at another position is refused", () => {
    const observed = profile(disassembly());
    const reference = reviewed(observed);
    compare("voboost-daemon", observed, reference);
    const moved = profile(disassembly().replace("12000:\t97ffff9a", "12010:\t97ffff9a"));
    assert.deepEqual(moved.pltCalls, reference.pltCalls);
    assert.throws(() => compare("voboost-daemon", moved, reference), /PLT transfers: missing \[bl connect@12000->11000\], unexpected \[bl connect@12010->11000\]/u);
    // An observed identity without a reviewed counterpart is never silently accepted.
    assert.throws(() => compare("voboost-daemon", observed, { ...reference, pltSites: undefined }), Blocked);
    // The count projection alone still refuses a different number.
    assert.throws(() => compare("voboost-daemon", { ...observed, pltCalls: { connect: 3, socket: 1 } }, reference), /PLT call sites: missing \[connect=2\], unexpected \[connect=3\]/u);
});

// Hand-assigned offsets and machine words. Neither the listing nor the expected
// profile is emitted from the binary decoder (or from each other).
function pie(): Buffer {
    const bytes = Buffer.alloc(0x2100);
    const half = (p: number, n: number) => bytes.writeUInt16LE(n, p);
    const word = (p: number, n: number) => bytes.writeUInt32LE(n, p);
    bytes.write("7f454c46020101", 0, "hex");
    half(16, 3); half(18, 183); word(20, 1); word(24, 0x1000); word(32, 64); word(40, 0x800);
    [64, 56, 5, 64, 12, 1].forEach((n, i) => half(52 + 2 * i, n));
    const segment = (i: number, type: number, flags: number, start: number, size: number) => {
        const p = 64 + i * 56;
        word(p, type); word(p + 4, flags); word(p + 8, start); word(p + 16, start);
        word(p + 32, size); word(p + 40, size);
    };
    segment(0, 3, 4, 0x1a0, 21);
    bytes.write("/system/bin/linker64\0", 0x1a0);
    segment(1, 1, 6, 0, 0x700);
    segment(2, 1, 5, 0x1000, 0x68);
    segment(3, 1, 6, 0x2000, 48);
    segment(4, 2, 6, 0x500, 0xf0);
    let key = 1;
    const section = (i: number, name: string, type: number, flags: number, start: number, size: number, stride = 0, link = 0, info = 0) => {
        const p = 0x800 + 64 * i;
        word(p, key); key += bytes.write(`${name}\0`, 0x200 + key);
        word(p + 4, type); word(p + 8, flags); word(p + 16, flags ? start : 0); word(p + 24, start);
        word(p + 32, size); word(p + 40, link); word(p + 44, info); word(p + 56, stride);
    };
    section(1, ".shstrtab", 3, 0, 0x200, 0x100);
    section(2, ".dynstr", 3, 2, 0x300, 36);
    section(3, ".dynsym", 11, 2, 0x340, 96, 24, 2, 1);
    section(4, ".gnu.version", 0x6fffffff, 2, 0x3a0, 8, 2, 3);
    section(5, ".gnu.version_r", 0x6ffffffe, 2, 0x3b0, 32, 0, 2, 1);
    section(6, ".rela.plt", 4, 2, 0x400, 72, 24, 3, 11);
    section(7, ".dynamic", 6, 3, 0x500, 0xf0, 16, 2);
    section(8, ".text", 1, 6, 0x1000, 16);
    section(9, ".plt", 1, 6, 0x1010, 80);
    section(10, ".tail", 1, 6, 0x1060, 8);
    section(11, ".got.plt", 1, 3, 0x2000, 48);
    bytes.write("\0libc.so\0connect\0socket\0unused\0LIBC\0", 0x300);
    [9, 17, 24].forEach((name, i) => {
        const p = 0x358 + i * 24;
        word(p, name); bytes[p + 4] = 0x12;
        half(0x3a2 + 2 * i, 2);
    });
    half(0x3b0, 1); half(0x3b2, 1); word(0x3b4, 1); word(0x3b8, 16);
    word(0x3c0, 0x50d63); half(0x3c6, 2); word(0x3c8, 31);
    // Shuffle RELA rows: only the decoded GOT slot identifies the stub.
    [2, 3, 1].forEach((symbol, i) => {
        const p = 0x400 + i * 24;
        word(p, 0x2010 + 8 * symbol); word(p + 8, 1026); word(p + 12, symbol);
    });
    [[1, 1], [3, 0x2000], [23, 0x400], [2, 72], [20, 7], [6, 0x340], [11, 24], [5, 0x300], [10, 36],
        [0x6ffffffb, 0x08000000], [0x6ffffff0, 0x3a0], [0x6ffffffe, 0x3b0], [0x6fffffff, 1], [9, 24], [0, 0]]
        .forEach(([tag, value], i) => { word(0x500 + 16 * i, tag); word(0x508 + 16 * i, value); });
    [0x1400000c, 0x9400000f, 0x14000001, 0xd503201f,
        0xa9bf7bf0, 0xb0000010, 0xf9400a11, 0x91004210, 0xd61f0220, 0xd503201f, 0xd503201f, 0xd503201f,
        0xb0000010, 0xf9400e11, 0x91006210, 0xd61f0220,
        0xb0000010, 0xf9401211, 0x91008210, 0xd61f0220,
        0xb0000010, 0xf9401611, 0x9100a210, 0xd61f0220,
        0x17fffff4, 0x97fffff3].forEach((n, i) => word(0x1000 + 4 * i, n));
    return bytes;
}

const listing = `Disassembly of section .text:
1000: 1400000c b 0x1030 <connect@plt>
1004: 9400000f bl 0x1040 <socket@plt>
1008: 14000001 b 0x100c
100c: d503201f nop // bl 0x1030 <connect@plt>
Disassembly of section .plt:
1010 <.plt>:
1010: a9bf7bf0 stp x16, x30, [sp, #-0x10]!
1014: b0000010 adrp x16, 0x2000
1018: f9400a11 ldr x17, [x16, #0x10]
101c: 91004210 add x16, x16, #0x10
1020: d61f0220 br x17
1024: d503201f nop
1028: d503201f nop
102c: d503201f nop
1030 <connect@plt>:
1030: b0000010 adrp x16, 0x2000 <connect@plt>
1034: f9400e11 ldr x17, [x16, #0x18]
1038: 91006210 add x16, x16, #0x18
103c: d61f0220 br x17
1040 <socket@plt>:
1040: b0000010 adrp x16, 0x2000
1044: f9401211 ldr x17, [x16, #0x20]
1048: 91008210 add x16, x16, #0x20
104c: d61f0220 br x17
1050 <unused@plt>:
1050: b0000010 adrp x16, 0x2000
1054: f9401611 ldr x17, [x16, #0x28]
1058: 9100a210 add x16, x16, #0x28
105c: d61f0220 br x17
Disassembly of section .tail:
1060: 17fffff4 b 0x1030 <connect@plt>
1064: 97fffff3 bl 0x1030 <connect@plt>`;

const expected: RoleProfile = {
    role: "voboost-daemon", reviewed: true, reviewedFrom: "synthetic",
    bindings: ["connect", "socket", "unused"].map(name => ({ name, versionIndex: 2, provider: "libc.so" })),
    needed: ["libc.so"], undefined: ["connect", "socket", "unused"].map((name) => ({ name, version: "LIBC", bind: "GLOBAL" })),
    pltCalls: { connect: 3, socket: 1 },
    pltSites: {
        stubs: [{ name: "connect", address: "1030" }, { name: "socket", address: "1040" }, { name: "unused", address: "1050" }],
        calls: [
            { name: "connect", site: "1000", target: "1030", opcode: "b" },
            { name: "socket", site: "1004", target: "1040", opcode: "bl" },
            { name: "connect", site: "1060", target: "1030", opcode: "b" },
            { name: "connect", site: "1064", target: "1030", opcode: "bl" },
        ],
    },
};
const dynsym = `Symbol table '.dynsym' contains 4 entries:
0: 0000 0 NOTYPE LOCAL DEFAULT UND
1: 0000 0 FUNC GLOBAL DEFAULT UND connect@LIBC (2)
2: 0000 0 FUNC GLOBAL DEFAULT UND socket@LIBC (2)
3: 0000 0 FUNC GLOBAL DEFAULT UND unused@LIBC (2)`;
const inspect = (text = listing, bytes = pie(), symbols = dynsym) =>
    observeImports(bytes, text, symbolRows(symbols), expected.needed);

test("the same LIBC label does not authorize a new provider or index", () => {
    const bytes = pie();
    // Two grouped Verneed headers, each supplying a different index named LIBC.
    bytes.write("libdl.so\0", 0x324);
    for (const offset of [0x800 + 7 * 64 + 32, 64 + 4 * 56 + 32, 64 + 4 * 56 + 40]) bytes.writeUInt32LE(0x100, offset);
    bytes.copy(bytes, 0x3d0, 0x3c0, 0x3d0);
    bytes.copy(bytes, 0x3e0, 0x3c0, 0x3d0);
    bytes.copy(bytes, 0x3c0, 0x3b0, 0x3c0);
    for (const [offset, value] of [[0x800 + 2 * 64 + 32, 45], [0x588, 45], [0x5e0, 1], [0x5e8, 36],
        [0x800 + 5 * 64 + 32, 64], [0x800 + 5 * 64 + 44, 2], [0x5c8, 2], [0x3b8, 32], [0x3bc, 16],
        [0x3c4, 36], [0x3c8, 32]]) bytes.writeUInt32LE(value, offset);
    bytes.writeUInt16LE(3, 0x3e6);
    bytes.writeUInt16LE(3, 0x3a6);
    const symbols = dynsym.replace("unused@LIBC (2)", "unused@LIBC (3)");
    const read = (rows: string) => observeImports(bytes, listing, symbolRows(rows), ["libc.so", "libdl.so"]);
    const reference = reviewed(read(symbols));
    assert.deepEqual(reference.bindings[2], { name: "unused", provider: "libdl.so", versionIndex: 3 });
    bytes.writeUInt16LE(3, 0x3a2);
    assert.throws(() => compare("voboost-daemon", read(symbols.replace("(2)", "(3)")), reference), /version bindings/);
    bytes.writeUInt16LE(2, 0x3a2);
    bytes.writeUInt32LE(36, 0x3b4);
    bytes.writeUInt32LE(1, 0x3c4);
    assert.throws(() => compare("voboost-daemon", read(symbols), reference), /version bindings/);
    for (const change of [{ versionIndex: 4 }, { provider: "libdl.so", versionIndex: 3 }]) {
        const altered = structuredClone(reference);
        Object.assign(altered.bindings[0], change);
        assert.throws(() => compare("voboost-daemon", altered, reference), /version bindings/);
    }
    const conflict = structuredClone(reference);
    conflict.bindings[0].versionIndex = 3;
    assert.throws(() => compare("voboost-daemon", conflict, reference), /invalid ELF version binding/);
    assert.throws(() => compare("voboost-daemon", { ...reference, bindings: [] }, { ...reference, bindings: [] }), /incomplete/);
});

test("indices and versions belong to individual dynsym rows, not a sorted set", () => {
    for (const symbols of [dynsym.replace("connect", "temp").replace("socket", "connect").replace("temp", "socket"),
        dynsym.replace("(2)", "(3)"), dynsym.replace(" (2)", "")])
        assert.throws(() => inspect(listing, pie(), symbols), /dynamic symbol or version index/);
});

test("reject unsupported and orphan relocation metadata even with intact JMPREL", () => {
    for (const tag of [17, 18, 19, 7, 8, 0x6ffffff9, 0x60000011]) {
        const bytes = pie();
        bytes.writeUInt32LE(tag, 0x5e0);
        bytes.writeUInt32LE(0x100, 0x800 + 7 * 64 + 32);
        bytes.writeUInt32LE(0x100, 64 + 4 * 56 + 32);
        bytes.writeUInt32LE(0x100, 64 + 4 * 56 + 40);
        assert.throws(() => inspect(listing, bytes), /relocation tag|.rela.dyn/);
    }
    for (const type of [4, 9, 19]) {
        const bytes = pie();
        bytes.writeUInt16LE(13, 60);
        bytes.writeUInt32LE(type, 0x800 + 12 * 64 + 4);
        assert.throws(() => inspect(listing, bytes), /relocation section|.rela.dyn/);
    }
});

test("definition tags and overlapping r_offset ranges cannot hide behind valid JMPREL", () => {
    const bytes = pie();
    for (const offset of [0x800 + 7 * 64 + 32, 64 + 4 * 56 + 32, 64 + 4 * 56 + 40]) bytes.writeUInt32LE(0x110, offset);
    for (const tag of [0x6ffffffc, 0x6ffffffd]) {
        bytes.writeUInt32LE(tag, 0x5e0);
        bytes.writeUInt32LE(1, 0x5e8);
        assert.throws(() => inspect(listing, bytes), /version definitions/);
    }
    bytes.writeUInt16LE(13, 60);
    bytes.write(".rela.dyn\0", 0x2f0);
    const section = 0x800 + 12 * 64;
    for (const [offset, value] of [[0, 0xf0], [4, 4], [8, 2], [16, 0x460], [24, 0x460], [32, 48], [40, 3], [56, 24]])
        bytes.writeUInt32LE(value, section + offset);
    for (const [offset, value] of [[0x5e0, 7], [0x5e8, 0x460], [0x5f0, 8], [0x5f8, 48],
        [0x460, 0x640], [0x468, 1027], [0x478, 0x648], [0x480, 1027]]) bytes.writeUInt32LE(value, offset);
    inspect(listing, bytes);
    for (const [offset, value] of [[0x460, 0x2018], [0x460, 0x201c], [0x460, 0x648], [0x468, 1031]]) {
        const changed = Buffer.from(bytes);
        changed.writeUInt32LE(value, offset);
        assert.throws(() => inspect(listing, changed), /overlaps PLTGOT|overlapping relocation/);
    }
});

test("independent RELA, code and listing include both branch directions and an unused stub", () => {
    const actual = inspect();
    assert.deepEqual(actual.pltSites, expected.pltSites);
    assert.deepEqual(actual.pltCalls, { connect: 3, socket: 1 });
    compare("voboost-daemon", actual, expected);
    assert.throws(() => compare("voboost-inject", actual, expected), /wrong reviewed role/);
    const changed = structuredClone(expected);
    changed.pltSites!.calls[0].opcode = "bl";
    assert.throws(() => compare("voboost-daemon", actual, changed), /PLT transfers/);
    const absent = { ...expected, pltSites: undefined };
    assert.throws(() => compare("voboost-daemon", absent, absent), Blocked);
    const badCount = { ...expected, pltCalls: { connect: 2, socket: 1 } };
    assert.throws(() => compare("voboost-daemon", badCount, badCount), /PLT counts/);
    const duplicate = structuredClone(expected);
    duplicate.pltSites!.calls.push(duplicate.pltSites!.calls[0]);
    assert.throws(() => compare("voboost-daemon", duplicate, duplicate), /invalid PLT transfer/);
    const empty = { ...expected, pltSites: { stubs: [], calls: [] } };
    assert.throws(() => compare("voboost-daemon", empty, empty), /empty PLT identity/);
});

test("a matching partial review cannot rescue a truncated observation", () => {
    const partial = structuredClone(expected);
    partial.pltSites!.calls.pop();
    partial.pltCalls.connect = 2;
    const truncated = listing.slice(0, listing.lastIndexOf("\n"));
    assert.deepEqual(parsePltIdentity(truncated), partial.pltSites);
    assert.throws(() => compare("voboost-daemon", inspect(truncated), partial), /ELF PLT: incomplete listing/);
    for (const text of [
        listing.replace(/^1004:.*\n/m, ""), listing.split("Disassembly of section .tail:")[0],
        listing.replace(/^1004:.*\n/m, "").replace(/1040 <socket@plt>:[\s\S]*?104c:.*\n/, ""),
        listing.replace("1050 <unused@plt>:\n", ""), listing.replace(" <socket@plt>", ""),
        listing.replace("b 0x100c", "bogus"), listing.replace("b 0x100c", "bl 0x100c"), listing.replace("0x100c", "0x1000"),
        listing.replace("1000:", "1000?"), listing.replace("1400000c", "1400000d"),
        listing.replace("0x1030", "0x1040"), listing.replace("connect@plt", "socket@plt"),
        listing.replace("1400000c b ", "1400000c bl "), listing.replace("1060:", "1064:"),
        listing.replace(/^1000:.*\n/m, "$&$&"), listing.replace(/^1030 <.*\n/m, "$&$&"),
        listing.replace(/^100c:.*\n/m, ""), listing.replace("nop //", ".word //"),
    ]) assert.throws(() => inspect(text), /ELF PLT/);
});

test("bad mappings, relocation, version, slot, prologue or branch fail independently of the listing", () => {
    for (const [offset, value] of [
        [0x5d0, 17], [0x5d0, 0], [18, 62], [64 + 112 + 32, 0x64], [0x800 + 8 * 64 + 8, 2], [0x800 + 6 * 64 + 32, 48],
        [0x528, 0x408], [0x538, 48], [0x548, 17], [0x558, 0x348], [0x568, 16], [0x5c8, 2],
        [0x400, 0x2018], [0x408, 1025], [0x40c, 4], [0x40c, 1], [0x410, 1], [0x3a4, 3], [0x3c8, 9],
        [0x1010, 0], [0x1054, 0xf9401211], [0x105c, 0], [0x1000, 0x1400000d],
    ]) {
        const bytes = pie();
        bytes.writeUInt32LE(value, offset);
        assert.throws(() => inspect(listing, bytes), /ELF PLT/, `at ${offset.toString(16)}`);
    }
});

test("the build directory follows CARGO_TARGET_DIR, including a relative spelling", () => {
    const previous = process.env.CARGO_TARGET_DIR;
    try {
        delete process.env.CARGO_TARGET_DIR;
        assert.equal(targetDirectory(), resolve(ROOT, "target"));
        assert.equal(artifactDirectory(), resolve(ROOT, "target", RELEASE));
        process.env.CARGO_TARGET_DIR = ".build-cache/inject-android";
        assert.equal(targetDirectory(), resolve(ROOT, ".build-cache/inject-android"));
        assert.equal(artifactDirectory(), resolve(ROOT, ".build-cache/inject-android", RELEASE));
        process.env.CARGO_TARGET_DIR = "/tmp/voboost-absolute-target";
        assert.equal(targetDirectory(), "/tmp/voboost-absolute-target");
        assert.equal(artifactDirectory(), resolve("/tmp/voboost-absolute-target", RELEASE));
    } finally {
        if (previous === undefined) delete process.env.CARGO_TARGET_DIR;
        else process.env.CARGO_TARGET_DIR = previous;
    }
});

test("both roles are required as regular non-empty files in the actual directory", () => {
    const directory = mkdtempSync(resolve(tmpdir(), "voboost-elf-"));
    try {
        const release = resolve(directory, RELEASE);
        mkdirSync(release, { recursive: true });
        writeFileSync(resolve(release, "voboost-daemon"), "daemon");
        assert.equal(artifact("voboost-daemon", directory), resolve(release, "voboost-daemon"));
        // The second role is never inferred from the first one.
        assert.throws(() => artifact("voboost-inject", directory), Blocked);
        writeFileSync(resolve(release, "voboost-inject"), "");
        assert.throws(() => artifact("voboost-inject", directory), /not a regular non-empty file/u);
        rmSync(resolve(release, "voboost-inject"));
        symlinkSync(resolve(release, "voboost-daemon"), resolve(release, "voboost-inject"));
        assert.throws(() => artifact("voboost-inject", directory), /not a regular non-empty file/u);
    } finally {
        rmSync(directory, { recursive: true, force: true });
    }
});

// Only the external Cargo/LLVM observations are simulated. Every receipt,
// transition, comparison and publish goes through its real CLI entry point.
test("capture through both adapters; a failed retry or a second run cannot reuse acceptance", () => {
    const root = mkdtempSync(resolve(ROOT, ".release-fixture-"));
    try {
        const target = resolve(root, "custom target/aarch64-linux-android/cache");
        const paths = sources(target, root), tools = resolve(root, "tools");
        const host = process.platform === "darwin" ? HOSTS[1] : HOSTS[0];
        const bin = ndkBin(root, host);
        const put = (path: string, data: string | Buffer, mode = 0o600) => {
            mkdirSync(dirname(path), { recursive: true });
            writeFileSync(path, data, { mode });
        };
        mkdirSync(tools);
        mkdirSync(resolve(root, "build"));
        for (const file of ["lib.ts", "android-artifacts.ts", "release-units.ts", "release-io.ts", "llvm-snapshot.ts", "check-elf-hardening.ts",
            "test-no-network-client.ts", "check-elf-imports.ts", "elf-plt.ts", "prepare-beta1-unsigned.ts", "prepare-beta1-unsigned.sh"])
            copyFileSync(resolve(ROOT, "tools", file), resolve(tools, file));
        const { metadata: original, lock } = fixture();
        const metadata: typeof original = JSON.parse(JSON.stringify(original).replaceAll(ROOT, root));
        metadata.target_directory = target;
        const profile = buildProfile(metadata, tree(), tree(true), host, metadata, tree(), tree(true));
        put(resolve(root, "Cargo.lock"), lock.map(({ name, version, source }) =>
            `[[package]]\nname = "${name}"\nversion = "${version}"\n${source ? `source = "${source}"\n` : ""}`).join("\n"));
        const hosts = Object.fromEntries(HOSTS.map(key => [key, profile.hosts[host]]));
        put(resolve(tools, "no-network-cargo-profile.json"), JSON.stringify({ ...profile, hosts, reviewed: true, reviewedFrom: REVIEWED_FROM }));
        const roles = Object.fromEntries(ROLES.map(role => [role, { ...expected, role, reviewedFrom: REVIEWED_FROM }]));
        put(resolve(tools, "elf-import-profile.json"), JSON.stringify({ schemaVersion: 2, ndk: NDK_REVISION,
            hosts: Object.fromEntries(HOSTS.map(key => [key, { roles }])) }));
        put(resolve(root, "source.properties"), "Pkg.Revision = " + NDK_REVISION + "\n");
        fixtureNdk(root, host);
        put(resolve(bin, "cargo"), `#!/usr/bin/env node
            if (process.env.FIXTURE_FAILURE === "cargo") process.exit(1);
            const outputs = ${JSON.stringify({ "--version": "cargo 1.98.0", "-vV": "cargo 1.98.0\nrelease: 1.98.0\nhost: " + host, metadata: JSON.stringify(metadata),
                tree: treeText(), dev: treeText(true) })};
            if (process.env.FIXTURE_FAILURE === "host") outputs["-vV"] += "\\nhost: other";
            outputs.metadata = JSON.stringify({ ...JSON.parse(outputs.metadata), target_directory: process.env.CARGO_TARGET_DIR });
            console.log(outputs[process.argv.includes("normal,build,dev") ? "dev" : process.argv[2]]);
        `, 0o755);
        const llvm = `#!/usr/bin/env node
            const fs = process.getBuiltinModule("fs"), input = fs.fstatSync(0);
            if (!input.isFile() || input.nlink !== 0) throw new Error("expected private anonymous snapshot");
            const bytes = fs.readFileSync(0);
            const name = bytes.toString();
            const shared = name.endsWith(".so"), fixed = name === "voboost-selinux";
            const outputs = ${JSON.stringify({ "--file-header": header(), "--program-headers": program(), "--sections": "sections",
                "--dynamic": dynamic().replace(/.*liblog\.so.*\n/, "").replace("5 entries", "4 entries"), "--dyn-syms": dynsym, "-d": listing })};
            if (shared || fixed) outputs["--program-headers"] = ${JSON.stringify(program(false))};
            if (fixed) { outputs["--file-header"] = ${JSON.stringify(header("EXEC (Executable file)"))}; outputs["--dynamic"] = ""; }
            if (name.includes("armeabi")) outputs["--file-header"] = ${JSON.stringify(header(undefined, "ARM", "ELF32"))};
            if (bytes.length > 4096 && bytes.readUInt32LE(0x1008) === 0x94000001) outputs["-d"] = outputs["-d"].replace("14000001 b", "94000001 bl");
            if (process.env.FIXTURE_FAILURE === "imports") outputs["-d"] = "truncated";
            if (process.env.FIXTURE_FAILURE === "hardening") outputs["--program-headers"] = "missing";
            console.log(outputs[process.argv[2]]);
            const role = bytes.length > 4096 && bytes.readUInt32LE(0x1008) === 0x94000001 ? "inject" : "daemon";
            if (process.env.FIXTURE_FAILURE === role + ":" + process.argv[2]) {
                // Even a complete-looking stdout cannot authorize a hung process.
                process.on("SIGTERM", () => {});
                fs.writeFileSync("stalled.pid", String(process.pid));
                setInterval(() => {}, 1000);
            }
        `;
        for (const tool of ["llvm-readelf", "llvm-objdump"]) put(resolve(bin, tool), llvm, 0o755);
        const env = { ...process.env, PATH: `${bin}:${process.env.PATH}`, ANDROID_NDK_HOME: root, NDK_HOME: root,
            CARGO_TARGET_DIR: relative(root, target), VOBOOST_RELEASE_CAPTURE: "", FIXTURE_FAILURE: "" };
        const cli = (file: string, ...args: string[]) => spawnSync(file.endsWith(".sh") ? "bash" : process.execPath,
            [resolve(tools, file), ...args], { cwd: root, encoding: "utf8", env, timeout: 25_000, killSignal: "SIGKILL" });
        const ok = (file: string, ...args: string[]) => {
            const result = cli(file, ...args);
            assert.equal(result.status, 0, `${file}: ${result.stdout} ${result.stderr}`);
            return result.stdout.trim();
        };
        const units = "release-units.ts", hardening = "check-elf-hardening.ts", cargo = "test-no-network-client.ts", imports = "check-elf-imports.ts";
        const adapters = ["prepare-beta1-unsigned.sh", "prepare-beta1-unsigned.ts"];
        const refused = () => {
            for (const adapter of adapters) {
                const result = cli(adapter, resolve(root, "refused"));
                assert.notEqual(result.status, 0);
                assert.match(result.stderr, /capture|evidence|changed|links|ENOENT|unsafe|restore differs/i);
            }
        };
        put(paths["voboost.rc"], "voboost.rc");
        const run = ok(units, "--temporary");
        const live = sources(resolve(run, "second"), run, root);
        Object.assign(paths, live);
        for (const pass of ["first", "second"]) {
            env.CARGO_TARGET_DIR = dirname(run);
            ok(units, "--pass", run, pass);
            const target = env.CARGO_TARGET_DIR = resolve(run, pass);
            const outputs = sources(target, run, root);
            for (const [i, role] of ROLES.entries()) {
                ok(units, "--begin", target, role);
                const file = outputs[role], bytes = pie();
                if (i) bytes.writeUInt32LE(0x94000001, 0x1008);
                const peer = resolve(dirname(file), "deps", `${role.replaceAll("-", "_")}-0123456789abcdef`);
                put(peer, bytes);
                linkSync(peer, file);
                const log = profile.android.packages.filter(({ name }) => !["serde_derive", "syn"].includes(name)).map(({ name, version }) => {
                    const pkg = metadata.packages.find((item) => item.name === name && item.version === version)!;
                    const binary = pkg.name === ROLES[0];
                    return JSON.stringify({ reason: "compiler-artifact", package_id: pkg.id, features: profile.android.features[name],
                        target: pkg.targets[binary ? i : 0], fresh: i !== 0 && !binary, profile: { test: false }, executable: binary ? file : null,
                        filenames: [binary ? file : resolve(dirname(file), "deps", `lib${name}.rlib`)] });
                });
                log.push(...hostRecords(metadata, target), JSON.stringify({ reason: "build-finished", success: true }));
                put(resolve(target, `${role}.jsonl`), log.join("\n"));
                ok(units, "--finish", target, role);
            }
        }
        for (const group of ["implant", "install", "uninstall", "restore", "selinux"]) ok(units, "--empty", run, group);
        for (const [name, file] of Object.entries(paths)) {
            if (!ROLES.some(role => role === name) && !["voboost.rc", "voboost-restore"].includes(name))
                put(file, name === RESTORE ? "voboost-restore" : name);
        }
        Object.assign(env, { VOBOOST_GENERATION_ROOT: run });
        const restore = paths["voboost-restore"];
        mkdirSync(dirname(restore), { recursive: true });
        symlinkSync(paths["voboost.rc"], restore);
        assert.match(cli(units, "--stage-restore").stderr, /unsafe staged restore/);
        assert.equal(readFileSync(paths["voboost.rc"], "utf8"), "voboost.rc");
        rmSync(restore);
        ok(units, "--stage-restore");
        for (const group of ["implant", "install", "uninstall", "restore", "selinux"]) ok(units, "--seal", run, group);
        env.CARGO_TARGET_DIR = relative(root, target);
        const revision = execFileSync("git", ["rev-parse", "HEAD"], { cwd: root, encoding: "utf8" }).trim();
        const capture = () => ok(units, "--capture", run, revision);
        assert.notEqual(cli(units, "--capture", run, "different").status, 0);
        env.FIXTURE_FAILURE = "host";
        assert.notEqual(cli(units, "--capture", run, revision).status, 0);
        env.FIXTURE_FAILURE = "";
        const first = env.VOBOOST_RELEASE_CAPTURE = capture();
        ok(hardening);
        const second = capture();
        env.VOBOOST_RELEASE_CAPTURE = second;
        assert.notEqual(cli(cargo, "--release").status, 0);
        env.VOBOOST_RELEASE_CAPTURE = first;
        env.CARGO_TARGET_DIR = target;
        assert.notEqual(cli(cargo, "--project-linux").status, 0);
        assert.notEqual(cli(cargo, "--release", "--candidate", "--project-linux").status, 0);
        const candidate = cli(cargo, "--release", "--candidate");
        assert.equal(candidate.status, 2, candidate.stderr);
        assert.match(candidate.stdout, /"reviewed": false/);
        const pair = cli(imports, "--candidate");
        assert.equal(pair.status, 2, pair.stderr);
        assert.match(pair.stdout, /"pltSites"/);
        assert.match(pair.stdout, /"schemaVersion": 1/);
        assert.match(pair.stdout, /"reviewedFrom": null/);
        refused();
        ok(cargo, "--release");
        refused();
        ok(imports);
        for (const adapter of adapters) {
            const output = resolve(root, `out-${adapter}`);
            ok(adapter, output);
            assert.deepEqual(readdirSync(output).sort(), [...NAMES].sort());
            for (const name of NAMES) assert.deepEqual(readFileSync(resolve(output, name)), readFileSync(paths[name]));
        }
        env.VOBOOST_RELEASE_CAPTURE = second;
        refused();
        // Two accepted captures, same revision and target. The product runner
        // must correlate stdout and the actual make parent's handoff.
        env.VOBOOST_RELEASE_CAPTURE = second;
        ok(hardening);
        ok(cargo, "--release");
        ok(imports);
        const runner = resolve(ROOT, "../../tools/release/native-capture.ts");
        const runPair = (recipe: string, success = false) => {
            put(resolve(root, "Makefile"), "build-android:\n\t@test -z \"$${VOBOOST_RELEASE_CAPTURE+x}\"\n\t@" + recipe + "\n");
            const result = spawnSync(process.execPath, ["--input-type=module", "-e",
                `import { buildNativeCapture } from ${JSON.stringify(runner)};
                const run = await buildNativeCapture(process.cwd(), 'authority', 'registry', process.cwd());
                for (const adapter of ['ts', 'sh']) await run(process.cwd() + '/pair-' + adapter, adapter);`],
                { cwd: root, env: { ...env, VOBOOST_RELEASE_CAPTURE: first, MAKEFLAGS: "-n" }, encoding: "utf8" });
            assert.ifError(result.error);
            assert.notEqual(result.status, null);
            assert.equal(result.status === 0, success, result.stderr);
        };
        const send = (token: string) => `VOBOOST_RELEASE_CAPTURE=${token} node tools/release-units.ts --handoff "$$PPID"`;
        const print = (token: string) => `echo VOBOOST_RELEASE_CAPTURE=${token}`;
        for (const recipe of [print(second), print(""), "true", print(second) + "; false",
            print(second) + "; " + print(first), send(first) + " && " + print(second),
            send(first) + " && " + send(second) + " && " + print(second)]) runPair(recipe);
        runPair(send(second) + " && " + print(second), true);
        for (const adapter of ["sh", "ts"]) ok(units, "--export", resolve(root, "pair-" + adapter), second);
        for (const invalid of ["", "bad"]) {
            env.VOBOOST_RELEASE_CAPTURE = invalid;
            assert.notEqual(cli(units, "--accepted").status, 0);
        }
        env.VOBOOST_RELEASE_CAPTURE = first;
        for (const wrong of [root + "/missing/..", root + " ", ""]) {
            env.NDK_HOME = wrong;
            assert.notEqual(cli(units, "--accepted").status, 0);
        }
        env.NDK_HOME = root;
        env.CARGO_TARGET_DIR = root;
        assert.notEqual(cli(units, "--accepted").status, 0);
        env.CARGO_TARGET_DIR = target;
        // Product composition runs make and the adapter as siblings. Simulate
        // the make process only; neither adapter gets a token from its env.
        const handoff = () => execFileSync("bash", ["-c", '"$1" "$2" --handoff "$$" || exit $?; :',
            "fixture-make", process.execPath, resolve(tools, units)], { cwd: root, env });
        handoff();
        const sibling = (file: string) => spawnSync(file.endsWith(".sh") ? "bash" : process.execPath,
            [resolve(tools, file), resolve(root, `sibling-${file}`)],
            { cwd: root, encoding: "utf8", env: { ...env, VOBOOST_RELEASE_CAPTURE: undefined } });
        for (const adapter of adapters) {
            const result = sibling(adapter);
            assert.equal(result.status, 0, result.stderr);
        }
        env.FIXTURE_FAILURE = "host";
        assert.notEqual(cli(adapters[0], resolve(root, "refused")).status, 0);
        env.FIXTURE_FAILURE = "";
        put(resolve(root, "source.properties"), "Pkg.Revision = 29.0.1\n");
        assert.notEqual(cli(imports).status, 0);
        put(resolve(root, "source.properties"), "Pkg.Revision = " + NDK_REVISION + "\n");
        refused();
        ok(imports);
        for (const [failure, gate, ...args] of [["host", imports], ["imports", imports], ["cargo", cargo, "--release"], ["hardening", hardening]]) {
            env.FIXTURE_FAILURE = failure;
            assert.notEqual(cli(gate, ...args).status, 0);
            env.FIXTURE_FAILURE = "";
            refused();
            if (gate === hardening) ok(hardening);
            if (gate !== imports) ok(cargo, "--release");
            ok(imports);
        }
        for (const fault of ["daemon:--file-header", "inject:-d"]) {
            env.FIXTURE_FAILURE = fault;
            const start = performance.now();
            const stalled = cli(imports);
            assert.equal(stalled.status, 2, stalled.stdout + stalled.stderr);
            assert.match(stalled.stdout, /timed out after (5000|10000) ms/);
            assert.doesNotMatch(stalled.stdout, /accepted release pair PASS|"pltSites"/);
            assert.ok(performance.now() - start < 25_000);
            const pid = Number(readFileSync(resolve(root, "stalled.pid"), "utf8"));
            assert.throws(() => process.kill(pid, 0), { code: "ESRCH" });
            env.FIXTURE_FAILURE = "";
            refused();
            ok(imports);
        }
        linkSync(paths[ROLES[0]], resolve(root, "foreign-link"));
        refused();
        rmSync(resolve(root, "foreign-link"));
        // Re-capture after the link count (and ctime) change. A non-role
        // substitution alone must now invalidate both real entry points.
        for (const role of ROLES) {
            env.CARGO_TARGET_DIR = resolve(run, "second");
            rmSync(resolve(env.CARGO_TARGET_DIR, `${role}.seal`));
            ok(units, "--finish", env.CARGO_TARGET_DIR, role);
        }
        env.CARGO_TARGET_DIR = target;
        env.VOBOOST_RELEASE_CAPTURE = capture();
        ok(hardening);
        ok(cargo, "--release");
        ok(imports);
        handoff();
        for (const adapter of adapters) assert.match(sibling(adapter).stderr, /ambiguous caller capture/);
        put(paths["voboost.rc"], "other configuration");
        refused();
    } finally { rmSync(root, { recursive: true, force: true }); }
});
