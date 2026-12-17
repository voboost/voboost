import { hostTestInputs } from "./host-test-inputs.ts";
import { readdirSync } from "node:fs";
import { join, relative } from "node:path";
import { main, requireValue, ROOT, runAnalysis, releaseEnvironment } from "./lib.ts";

// Static analyzer gate: every first-party C/C++ source must produce zero
// clang static analyzer findings when analyzed against the Android target.
//
// Findings inside third_party/ are vendored code and are ignored by path.
// First-party findings can only exist as exact entries of EXPECTED_FINDINGS:
// each entry is an individually adjudicated non-defect. The gate fails on any
// finding outside the list and on any list entry that no longer matches, so a
// changed line forces re-adjudication instead of silently keeping a stale
// exemption.
interface Finding {
    file: string;
    line: number;
    column: number;
    check: string;
}

const EXPECTED_FINDINGS: Finding[] = [
    // Re-adjudicated 2026-12-15: initial bootstrap, every flag
    // restoration and rebind fail before publication unless this reply FD is
    // O_NONBLOCK. test-native-faults executes the exact production flag block
    // with failing F_GETFL/F_SETFL; test-implant-downlink executes empty live
    // pipe/EAGAIN and final D/A+HUP. The shared framer requires the mutex.
    // Watcher, saved receipt and mutation ACK share one drain (64 reads max).
    // Watcher polls before locking; synchronous receipts poll with zero timeout.
    { file: "implant/downlink_watch_read.h", line: 27, column: 29, check: "unix.BlockInCriticalSection" },
    // Rechecked 2026-12-16 after extracting bootstrap cleanup: all three
    // reads still follow POLLIN on the same nonblocking reply descriptor.
    // Legacy State.get: monotonic 500 ms deadline and EAGAIN/EINTR retry.
    { file: "implant/implant.cpp", line: 1873, column: 25, check: "unix.BlockInCriticalSection" },
    // Detailed State.get: same nonblocking FD and monotonic 500 ms deadline.
    { file: "implant/implant.cpp", line: 2007, column: 25, check: "unix.BlockInCriticalSection" },
    // Logs exchange: monotonic 1000 ms deadline and EAGAIN/EINTR retry.
    { file: "implant/implant.cpp", line: 2323, column: 25, check: "unix.BlockInCriticalSection" },
    // NDK checker enters a critical section even when trylock returns nonzero
    // in the preceding rejected diagnostic. This test read FD is O_NONBLOCK,
    // bounded poll proves bytes present, and mutex trylock/destroy prove release.
    { file: "implant/hook_stage_record_test.cpp", line: 72, column: 22, check: "unix.BlockInCriticalSection" },
];

const TARGET_TRIPLE = "aarch64-linux-android29";

const GROUPS: { sources: string[]; flags: string[]; compiler: "clang" | "clang++" }[] = [
    {
        compiler: "clang",
        sources: ["injector/*.c"],
        flags: ["-Iinjector", "-D_GNU_SOURCE"],
    },
    {
        compiler: "clang",
        sources: ["selinux/*.c"],
        flags: [
            "-Iselinux",
            "-Ithird_party/yyjson/src",
            "-Ibuild/third-party-source/libsepol/include",
            "-Ibuild/third-party-source/libsepol/cil/include",
            "-Ibuild/third-party-source/libsepol/src",
            "-DEMBEDDED_PUBKEY_HEX=00",
        ],
    },
    {
        compiler: "clang++",
        sources: ["implant/*.cpp"],
        flags: [
            "-std=c++20",
            "-Iimplant",
            "-Iimplant/include",
            "-Ibuild",
            "-Ithird_party/yyjson/src",
            "-Ithird_party/dobby/include",
            "-Ithird_party/lsplant/lsplant/src/main/jni/include",
            "-D_GNU_SOURCE",
        ],
    },
];

function analyzeGroup(toolchainBin: string, group: (typeof GROUPS)[number]): Finding[] {
    const findings: Finding[] = [];
    for (const pattern of group.sources) {
        const directory = pattern.slice(0, pattern.lastIndexOf("/"));
        const extension = pattern.slice(pattern.lastIndexOf("."));
        for (const entry of readdirSync(join(ROOT, directory)).sort()) {
            if (!entry.endsWith(extension)) continue;
            const file = join(ROOT, directory, entry);
            const output = runAnalysis(join(toolchainBin, group.compiler), [
                "--analyze",
                ...hostTestInputs(entry),
                `--target=${TARGET_TRIPLE}`,
                `--sysroot=${join(toolchainBin, "..", "sysroot")}`,
                ...(file.endsWith("/inline_hook_transaction_test.cpp")
                    ? ["-Ibuild/third-party-source/lsplant/lsplant/src/main/jni/include", ...group.flags, "-std=c++23"]
                    : group.flags),
                file,
            ], relative(ROOT, file));
            for (const line of output.split("\n")) {
                const match = /^(\S+?):(\d+):(\d+): (warning|error): (?:.*?) \[([^\]]+)\]$/.exec(line);
                if (match) {
                    if (match[4] === "error") {
                        throw new Error(`lint-analyzer: ${relative(ROOT, file)} failed to analyze: ${line}`);
                    }
                    findings.push({
                        file: relative(ROOT, match[1]),
                        line: Number(match[2]),
                        column: Number(match[3]),
                        check: match[5],
                    });
                } else if (/^[^:\s].*: fatal error:/.test(line)) {
                    throw new Error(`lint-analyzer: ${relative(ROOT, file)}: ${line}`);
                }
            }
        }
    }
    return findings;
}

main(() => {
    const toolchainBin = releaseEnvironment().bin;

    const firstParty = (finding: Finding) => !finding.file.split("/").includes("third_party");
    const actual = GROUPS.flatMap((group) => analyzeGroup(toolchainBin, group)).filter(firstParty);

    const key = (finding: Finding) => `${finding.file}:${finding.line}:${finding.column}:${finding.check}`;
    const expectedKeys = new Set(EXPECTED_FINDINGS.map(key));
    const actualKeys = new Set(actual.map(key));

    const unexpected = actual.filter((finding) => !expectedKeys.has(key(finding)));
    for (const finding of unexpected) {
        console.error(`lint-analyzer: unexpected finding ${key(finding)}`);
    }
    const stale = EXPECTED_FINDINGS.filter((finding) => !actualKeys.has(key(finding)));
    for (const finding of stale) {
        console.error(`lint-analyzer: stale exemption ${key(finding)} no longer matches the code; re-adjudicate and update EXPECTED_FINDINGS`);
    }
    requireValue(unexpected.length === 0 && stale.length === 0,
        `lint-analyzer: ${unexpected.length} unexpected finding(s), ${stale.length} stale exemption(s)`);
    console.log(`lint-analyzer: ${actual.length} adjudicated finding(s), zero unexpected`);
}, "lint-analyzer");
