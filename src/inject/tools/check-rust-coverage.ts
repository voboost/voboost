#!/usr/bin/env node

import {readFileSync} from "node:fs";
import {basename, resolve} from "node:path";
import {ROOT, main, requireValue} from "./lib.ts";

type FunctionCoverage = {name: string; count: number; filenames: string[]; regions: number[][]};
type FileCoverage = {filename: string; summary: {lines: {covered: number}; branches: {covered: number}}};
type Export = {data: Array<{functions: FunctionCoverage[]; files: FileCoverage[]}>};

// Check each report independently: the two daemon binaries do not share a test harness.
const REQUIRED: Record<string, Record<string, string[]>> = {
    contract: {
        "contract/agent_catalog.rs": ["AgentCatalog::parse", "AgentCatalog::canonical_bytes"],
        "contract/apk.rs": ["signer_sha256_v2_v3"],
        "common/contracts/src/apk_signer.rs": [
            "certificate", "signer_sha256_from_block", "signer_sha256_from_block_checked",
            "signer_certificate_from_block_checked",
        ],
        "contract/operation.rs": ["OperationLease::acquire_in", "OperationLease::publish"],
    },
    daemon: {"daemon/src/owner/main.rs": ["serve_admitted"]},
    inject: {"daemon/src/product_candidate.rs": [
        "ProductCandidateStore::recover_product_activation", "continue_generation_only_with_cut",
    ]},
    install: {
        "install/src/main.rs": ["drive_transaction_with", "create_private_recovery_transaction"],
        "install/src/fresh.rs": ["classify_package_probe"],
        "install/src/policy.rs": ["open_verified_live_program", "VerifiedProgram::verify_unchanged"],
    },
    restore: {"restore/src/main.rs": ["drive_restore_phases", "validate_archived_init_authority"]},
    uninstall: {"uninstall/src/transaction.rs": ["run_terminal_transition", "terminal_cleanup_boot_allowed"]},
};

const TARGET_ONLY_EXCLUSIONS = [
    ["install/src/main.rs:run_device_transaction", "Android PackageManager, init, SELinux and reboot adapter", "Installer early partial-recovery publication"],
    ["restore/src/main.rs:run", "Android fixed paths, init parent, SELinux and reboot adapter", "Restore lease target ordering"],
    ["uninstall/src/transaction.rs:run_phase_machine", "Android PackageManager, init successor and SELinux teardown domain", "End-to-end teardown-domain reachability"],
    ["daemon/src/lifecycle.rs:run_daemon", "resident Android process, abstract socket, injection and init reboot loop", "Target init supervision"],
] as const;

function executed(count: number): boolean {
    return Number.isSafeInteger(count) && count > 0;
}

export function checkReport(target: string, report: Export): void {
    requireValue(report.data.length === 1, `Rust coverage expected one export for ${target}`);
    const {functions, files} = report.data[0];
    for (const [path, names] of Object.entries(REQUIRED[target])) {
        const filename = resolve(ROOT, path);
        const matches = files.filter(file => file.filename === filename);
        requireValue(matches.length === 1, `Rust coverage requires one ${path} in ${target}`);
        const {lines, branches} = matches[0].summary;
        requireValue(executed(lines.covered), `Rust coverage executes no lines in ${path}`);
        requireValue(executed(branches.covered), `Rust coverage executes no branches in ${path}`);
        const source = readFileSync(filename, "utf8").split("\n");
        for (const name of names) {
            // Rust v0 uses length-prefixed identifiers. Match the defining region too:
            // neither a similarly named test, a closure nor an alias is the function.
            const identifiers = name.split("::");
            const symbol = identifiers.map(id => `${id.length}${id}`).join("");
            const declaration = new RegExp(`\\bfn\\s+${identifiers.at(-1)}\\b`);
            const found = functions.some(fn => {
                if (!executed(fn.count)) return false;
                const generic = fn.name.startsWith("_RINv");
                if (generic ? !fn.name.includes(symbol) : !fn.name.startsWith("_RNv") || !fn.name.endsWith(symbol)) return false;
                const [line, , , , count, fileId] = fn.regions[0];
                return fn.filenames[fileId] === filename && executed(count) && declaration.test(source[line - 1]);
            });
            requireValue(found, `Rust coverage never executes ${path}:${name} in ${target}`);
        }
    }
}

if (import.meta.main) main(() => {
    const paths = process.argv.slice(2);
    const reports = new Map(paths.map(path => [basename(path), path]));
    requireValue(reports.size === paths.length, "Rust coverage report list contains duplicates");
    for (const target of Object.keys(REQUIRED)) {
        const name = `rust-coverage-${target}.json`;
        const path = reports.get(name);
        requireValue(path, `Rust coverage omits required report ${name}`);
        checkReport(target, JSON.parse(readFileSync(path, "utf8")));
    }
    requireValue(reports.size === Object.keys(REQUIRED).length, "Unexpected Rust coverage report");
    for (const [symbol, reason, limitation] of TARGET_ONLY_EXCLUSIONS) {
        console.log(`target only: ${symbol} — ${reason} (${limitation})`);
    }
    process.stdout.write("rust-coverage: critical production functions, lines, and branches executed; target-only exclusions are explicit\n");
}, "rust-coverage");
