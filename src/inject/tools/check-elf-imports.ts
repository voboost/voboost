#!/usr/bin/env node

// Dynamic import surface of the two shipped Android ELF roles, read with the
// NDK r29 LLVM tools after the last reproducible rebuild. The only reference is
// a reviewed closed profile per binary: an absent, empty, unreviewed or
// non-matching profile is reported, never counted as a pass.

import { runLLVM } from "./llvm-snapshot.ts";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { Blocked, ROOT, layers, HOSTS, REVIEWED_FROM, NDK_REVISION } from "./lib.ts";
import type { Layer, Host } from "./lib.ts";
import { verifyPlt } from "./elf-plt.ts";

import { ROLES } from "./android-artifacts.ts";
import type { Role } from "./android-artifacts.ts";
import { beginAudit } from "./release-units.ts";
export * from "./android-artifacts.ts";

export const PROFILE = "tools/elf-import-profile.json";
export type DynamicSymbol = { name: string; version: string | null; bind: "GLOBAL" | "WEAK" };
export type PltStub = { name: string; address: string };
export type PltCall = { name: string; site: string; target: string; opcode: "b" | "bl" };
/** Complete PLT identity: every named stub and every direct transfer, with positions. */
export type PltIdentity = { stubs: PltStub[]; calls: PltCall[] };
export type VersionBinding = { name: string; versionIndex: number; provider: string };
export type ImportProfile = { bindings: VersionBinding[]; needed: string[]; undefined: DynamicSymbol[]; pltCalls: Record<string, number>; pltSites?: PltIdentity };
export type RoleProfile = ImportProfile & { role: Role; reviewed: boolean; reviewedFrom: string | null };
export type ProfileFile = { schemaVersion: 1; ndk: string; roles: Record<Role, RoleProfile> };
export type Tools = { readelf: string; objdump: string };

export type Reference = { schemaVersion: 2; ndk: string; hosts: Record<Host, Pick<ProfileFile, "roles">> };

// Select one entire pair before observing either binary. Never search the
// other host for a better match, even when only a single PLT site differs.
export function selectPair(reference: Reference, host: Host) {
    if (reference.schemaVersion !== 2 || reference.ndk !== NDK_REVISION || !HOSTS.includes(host) ||
        Object.keys(reference.hosts).length !== HOSTS.length) throw new Blocked("unsupported ELF reference or host");
    for (const key of HOSTS) {
        const roles = reference.hosts[key]?.roles;
        if (!roles || Object.keys(roles).length !== ROLES.length) throw new Blocked("expected two reviewed roles");
        for (const role of ROLES) {
            const entry = roles[role];
            if (entry?.role !== role || entry.reviewed !== true || entry.reviewedFrom !== REVIEWED_FROM ||
                !entry.needed.length || !entry.undefined.length || !entry.bindings.length)
                throw new Blocked(key + ": incomplete or unreviewed " + role);
            bindings(entry);
            validatedSites(role, entry);
        }
    }
    return reference.hosts[host];
}

function run(command: string, arguments_: string[], input: Buffer): string {
    const output = runLLVM(command, arguments_, input);
    if (output.trim() === "") throw new Blocked(`${command} ${arguments_[0]} printed nothing`);
    return output;
}

export function parseFileHeader(text: string): { class: string; data: string; type: string; machine: string } {
    const header = (key: string): string => {
        const match = new RegExp(`^  ${key}:\\s+(\\S.*?)\\s*$`, "m").exec(text);
        if (!match) throw new Error(`ELF header lacks ${key}`);
        return match[1];
    };
    if (!/^ELF Header:/m.test(text)) throw new Error("ELF header was not printed");
    const type = /^(\S+)/.exec(header("Type"))?.[1];
    if (!type) throw new Error("ELF type is not rendered");
    return { class: header("Class"), data: header("Data"), type, machine: header("Machine") };
}

/**
 * PIE executable identity. ET_DYN alone also describes a shared library, so an
 * executable must additionally carry an interpreter and the DF_1_PIE flag; a
 * shared library is checked separately and never required to have either.
 */
export function assertPieExecutable(
    header: { class: string; data: string; type: string; machine: string },
    programHeaders: string,
    dynamic: string,
): void {
    if (header.class !== "ELF64" || header.machine !== "AArch64" || !header.data.startsWith("2's complement, little endian"))
        throw new Error(`ABI is ${header.class}/${header.machine}/${header.data}, not ELF64/AArch64/little-endian`);
    if (header.type !== "DYN") throw new Error(`ELF type is ${header.type}, not PIE (DYN)`);
    if (!/^\s*INTERP\b/m.test(programHeaders)) throw new Error("PIE executable lacks the INTERP program header");
    if (!/\(FLAGS_1\)[^\n]*\bPIE\b/.test(dynamic)) throw new Error("PIE executable lacks the DF_1_PIE dynamic flag");
}

export function parseNeeded(text: string): string[] {
    if (!/^Dynamic section at offset/m.test(text)) throw new Error("dynamic section was not printed");
    const count = /contains (\d+) entries:/.exec(text);
    let rows = 0;
    const needed: string[] = [];
    for (const line of text.split("\n")) {
        if (!line.trim() || /^Dynamic section/.test(line) || /^\s+Tag\s+Type/.test(line)) continue;
        const match = /^\s+0x[0-9a-f]+\s+\(([A-Z0-9_]+)\)\s+(.*)$/.exec(line);
        if (!match) throw new Error(`dynamic entry did not parse: ${line.trim()}`);
        rows++;
        if (match[1] !== "NEEDED") continue;
        const library = /^Shared library: \[([^\]]+)\]$/.exec(match[2]);
        if (!library) throw new Error(`DT_NEEDED entry did not parse: ${line.trim()}`);
        needed.push(library[1]);
    }
    if (!count || rows !== Number(count[1])) throw new Error("incomplete dynamic section");
    return needed.sort();
}

const ROW = /^\s*(\d+):\s+[0-9a-f]+\s+\S+\s+(\S+)\s+(GLOBAL|WEAK|LOCAL)\s+(\S+)\s+(UND|\d+|ABS)\s+(\S.*)$/;

/** Every undefined dynamic symbol, weak or global, with its version. The complete table must parse. */
export type SymbolRow = DynamicSymbol & { index: number; versionIndex: number | null; defined: boolean };

export function parseDynamicSymbols(text: string): DynamicSymbol[] {
    return importSurface(symbolRows(text));
}

function importSurface(rows: SymbolRow[]): DynamicSymbol[] {
    return rows.filter((row) => !row.defined).map(({ name, version, bind }) => ({ name, version, bind }))
        .sort((a, b) => a.name.localeCompare(b.name) || (a.version ?? "").localeCompare(b.version ?? ""));
}

export function symbolRows(text: string): SymbolRow[] {
    const count = /Symbol table '\.dynsym' contains (\d+) entries:/.exec(text);
    if (!count) throw new Error("the .dynsym table was not printed");
    const symbols: SymbolRow[] = [];
    let rows = 0;
    for (const line of text.split("\n")) {
        if (!line.trim() || /Symbol table '/.test(line) || /^\s+Num:\s+Value/.test(line)) continue;
        if (rows === 0 && /^\s*0:\s+0+\s+0 NOTYPE\s+LOCAL\s+DEFAULT\s+UND\s*$/.test(line)) {
            rows++;
            continue;
        }
        const match = ROW.exec(line);
        if (!match) throw new Error(`dynamic symbol row did not parse: ${line.trim()}`);
        if (Number(match[1]) !== rows || !rows) throw new Error("invalid dynamic symbol index");
        rows += 1;
        const symbol = /^([^@\s]+)(?:@([^@\s]+))?(?:\s+\((\d+)\))?$/.exec(match[6]);
        if (!symbol || (symbol[3] && !symbol[2]) || match[3] === "LOCAL")
            throw new Error(`symbol name did not parse: ${match[6]}`);
        symbols.push({ index: Number(match[1]), defined: match[5] !== "UND", name: symbol[1],
            version: symbol[2] ?? null, versionIndex: symbol[3] ? Number(symbol[3]) : null,
            bind: match[3] as DynamicSymbol["bind"] });
    }
    if (rows !== Number(count[1])) throw new Error(`.dynsym declares ${count[1]} entries but ${rows} parsed`);
    return symbols;
}

/** Direct transfers (`b`/`bl`) into PLT stubs, per imported name; a changed count is reviewed by hand. */
export function parsePltCalls(text: string): Record<string, number> {
    if (!/<[^>]+@plt>/.test(text)) throw new Error("no PLT stub is named in the disassembly");
    const counts: Record<string, number> = {};
    for (const line of text.split("\n")) {
        const match = PLT_CALL.exec(line);
        if (match) counts[match[5]] = (counts[match[5]] ?? 0) + 1;
    }
    if (!Object.keys(counts).length) throw new Error("no direct PLT calls observed");
    return Object.fromEntries(Object.entries(counts).sort(([a], [b]) => a.localeCompare(b)));
}

const PLT_LABEL = /^\s*([0-9a-f]+)\s+<([^>]+)@plt>:\s*$/;
const PLT_CALL = /^\s*([0-9a-f]+):\s+([0-9a-f]+)\s+(bl|b)\s+(0x[0-9a-f]+)\s+<([^>]+)@plt>/;
/** One canonical spelling of an address, so a padded label and a `0x` operand compare equal. */
const address = (value: string): string => BigInt(value.startsWith("0x") ? value : `0x${value}`).toString(16);

/**
 * The complete PLT table of one disassembly: every named stub and every direct
 * transfer, each with its position. A count per name cannot tell a partial
 * listing from a complete one, so a referenced stub that is not disassembled,
 * a call whose target is not the named stub, or a moved call site is refused.
 */
export function parsePltIdentity(text: string): PltIdentity {
    const stubs = new Map<string, string>();
    const calls: PltCall[] = [];
    for (const line of text.split("\n")) {
        const label = PLT_LABEL.exec(line);
        if (label) {
            const value = address(label[1]);
            const previous = stubs.get(label[2]);
            if (previous !== undefined || [...stubs.values()].includes(value))
                throw new Error(`PLT stub ${label[2]} is defined twice at ${previous} and ${value}`);
            stubs.set(label[2], value);
            continue;
        }
        const call = PLT_CALL.exec(line);
        if (call) calls.push({ name: call[5], site: address(call[1]), target: address(call[4]), opcode: call[3] === "bl" ? "bl" : "b" });
    }
    if (stubs.size === 0) throw new Error("no PLT stub is defined in the disassembly");
    if (calls.length === 0) throw new Error("no direct PLT call is disassembled");
    for (const match of text.matchAll(/<([^>]+)@plt>/g))
        if (!stubs.has(match[1]))
            throw new Error(`PLT stub ${match[1]} is referenced but not disassembled; the listing is partial`);
    for (const call of calls)
        if (stubs.get(call.name) !== call.target)
            throw new Error(`PLT call to ${call.name} targets 0x${call.target}, not the stub at 0x${stubs.get(call.name)}`);
    return {
        stubs: [...stubs].map(([name, value]) => ({ name, address: value })).sort((a, b) => a.address.localeCompare(b.address)),
        calls: calls.sort((a, b) => a.site.localeCompare(b.site) || a.name.localeCompare(b.name)),
    };
}

/** One binary through the LLVM tools; nothing is inferred from its name or strings. */
// LLVM omits the numeric suffix in --dyn-syms. Match its separate VERSYM
// listing by position, not by name (multiple providers can export LIBC).
export function versionedRows(rows: SymbolRow[], text: string): SymbolRow[] {
    const lines = text.trim().split("\n");
    const header = /^Version symbols section '\.gnu\.version' contains (\d+) entries:$/.exec(lines[0]);
    if (!header || Number(header[1]) !== rows.length + 1 || !lines[1]?.endsWith("(.dynsym)"))
        throw new Error("invalid VERSYM header");
    const result: SymbolRow[] = [];
    let index = 0;
    for (const line of lines.slice(2)) {
        if (!line.trim()) break;
        const row = /^\s*([\da-f]+):((?:\s+\d+ \([^()\s]+\))+)$/.exec(line.trimEnd());
        if (!row || parseInt(row[1], 16) !== index) throw new Error("invalid VERSYM position");
        for (const [, value, name] of row[2].matchAll(/(\d+) \(([^()\s]+)\)/g)) {
            const id = Number(value);
            if (index++ === 0) {
                if (id !== 0 || name !== "*local*") throw new Error("invalid null VERSYM");
                continue;
            }
            const symbol = rows[index - 2];
            if (!symbol || id < 1 || id >= 0x8000 || (id === 1) !== (symbol.version === null) ||
                name !== (symbol.version ?? "*global*") || (symbol.versionIndex !== null && symbol.versionIndex !== id))
                throw new Error("inconsistent VERSYM entry");
            result.push({ ...symbol, versionIndex: id === 1 ? null : id });
        }
    }
    if (result.length !== rows.length) throw new Error("incomplete VERSYM listing");
    return result;
}

export function observe(tools: Tools, file: string | Buffer): ImportProfile {
    // All tools read the same snapshot, not a path reopened by each process.
    const bytes = typeof file === "string" ? readFileSync(file) : file;
    const read = (...args: string[]) => run(tools.readelf, args, bytes);
    const header = parseFileHeader(read("--file-header"));
    const dynamic = read("--dynamic");
    assertPieExecutable(header, read("--program-headers"), dynamic);
    const rows = symbolRows(read("--dyn-syms", "--wide"));
    const imports = rows.some((row) => row.version && row.versionIndex === null)
        ? versionedRows(rows, read("--version-info", "--wide")) : rows;
    return observeImports(bytes, run(tools.objdump, ["-d", "--disassemble-zeroes"], bytes), imports, parseNeeded(dynamic));
}

function counts(identity: PltIdentity): Record<string, number> {
    const result = new Map<string, number>();
    for (const { name } of identity.calls) result.set(name, (result.get(name) ?? 0) + 1);
    return Object.fromEntries([...result].sort(([a], [b]) => a.localeCompare(b)));
}

export function observeImports(bytes: Buffer, listing: string, imports: SymbolRow[], needed: string[]): ImportProfile {
    const { pltSites, bindings } = verifyPlt(bytes, listing, imports, needed);
    return { bindings, needed, undefined: importSurface(imports), pltCalls: counts(pltSites), pltSites };
}

function same(label: string, expected: string[], actual: string[]): void {
    const missing = expected.filter((item) => !actual.includes(item));
    const extra = actual.filter((item) => !expected.includes(item));
    if (JSON.stringify([...expected].sort()) !== JSON.stringify([...actual].sort()))
        throw new Error(`${label}: missing [${missing.join(", ")}], unexpected [${extra.join(", ")}]`);
}
function symbols(profile: ImportProfile): string[] {
    return profile.undefined.map((item) => `${item.bind} ${item.name}${item.version ? `@${item.version}` : ""}`).sort();
}
function sites(profile: ImportProfile): string[] {
    return Object.entries(profile.pltCalls).map(([name, count]) => `${name}=${count}`).sort();
}
function stubLines(identity: PltIdentity): string[] {
    return identity.stubs.map((stub) => `${stub.name}@${stub.address}`).sort();
}
function callLines(identity: PltIdentity): string[] {
    return identity.calls.map((call) => `${call.opcode} ${call.name}@${call.site}->${call.target}`).sort();
}

function validatedSites(role: Role, profile: ImportProfile): PltIdentity {
    const identity = profile.pltSites;
    if (!identity) throw new Blocked(`${role}: missing PLT identity`);
    const valid = (pc: string) => typeof pc === "string" && /^[1-9a-f][0-9a-f]*$/.test(pc) &&
        Number.isSafeInteger(parseInt(pc, 16)) && parseInt(pc, 16) % 4 === 0;
    const labels = new Map<string, string>();
    const addresses = new Set<string>();
    for (const { name, address } of identity.stubs) {
        if (!valid(address) || addresses.has(address) || labels.has(name) || !name ||
            profile.undefined.filter((item) => item.name === name).length !== 1) throw new Error(`${role}: invalid PLT stub`);
        labels.set(name, address);
        addresses.add(address);
    }
    if (!identity.calls.length) throw new Error(`${role}: empty PLT identity`);
    for (const { name, target, site, opcode } of identity.calls) {
        if (!valid(site) || addresses.has(site) || !labels.has(name) || labels.get(name) !== target || (opcode !== "b" && opcode !== "bl"))
            throw new Error(`${role}: invalid PLT transfer`);
        addresses.add(site);
    }
    if (Object.values(profile.pltCalls).some((n) => !Number.isSafeInteger(n) || n <= 0))
        throw new Error(`${role}: invalid PLT count`);
    same(`${role} PLT counts`, sites({ ...profile, pltCalls: counts(identity) }), sites(profile));
    return identity;
}

// LIBC is shared by libc.so and libdl.so. Neither a name-only profile nor
// an unbound list of providers identifies the requirement of each import.
function bindings(profile: ImportProfile): string[] {
    if (!Array.isArray(profile.bindings)) throw new Blocked("missing ELF version bindings");
    const names = new Set(profile.undefined.filter(item => item.version !== null).map(item => item.name));
    const versions = new Map<number, string>();
    const result = profile.bindings.map(({ name, versionIndex, provider }) => {
        const key = JSON.stringify([provider, profile.undefined.find(item => item.name === name)?.version]);
        if (!names.delete(name) || !profile.needed.includes(provider) || !Number.isInteger(versionIndex) ||
            versionIndex < 2 || versionIndex >= 0x8000 || (versions.has(versionIndex) && versions.get(versionIndex) !== key))
            throw new Error("invalid ELF version binding");
        versions.set(versionIndex, key);
        return JSON.stringify([name, versionIndex, provider]);
    });
    if (names.size) throw new Error("incomplete ELF version bindings");
    return result.sort();
}

/** Exact equality with the reviewed profile of this role; nothing self-accepts. */
export function compare(role: Role, observed: ImportProfile, reviewed: RoleProfile | null): void {
    if (!reviewed || reviewed.reviewed !== true)
        throw new Blocked(`${role}: reviewed import profile is required in ${PROFILE} (print it with --candidate, review both binaries, then commit reviewed=true)`);
    if (!reviewed.reviewedFrom) throw new Error(`${role}: profile does not name the reviewed source revision`);
    if (reviewed.needed.length === 0 || reviewed.undefined.length === 0 || sites(reviewed).length === 0)
        throw new Error(`${role}: reviewed profile is empty; an empty import surface is not a reference`);
    same(`${role} DT_NEEDED`, reviewed.needed, observed.needed);
    same(`${role} undefined symbols`, symbols(reviewed), symbols(observed));
    same(`${role} version bindings`, bindings(reviewed), bindings(observed));
    same(`${role} PLT call sites`, sites(reviewed), sites(observed));
    if (reviewed.role !== role) throw new Error(`${role}: wrong reviewed role`);
    const expected = validatedSites(role, reviewed), actual = validatedSites(role, observed);
    same(`${role} PLT stubs`, stubLines(expected), stubLines(actual));
    same(`${role} PLT transfers`, callLines(expected), callLines(actual));
}

function gate(): void {
    const print = process.argv.includes("--candidate");
    let tools: Tools | null = null;
    let profile: Pick<ProfileFile, "roles"> | null = null;
    let release: ReturnType<typeof beginAudit> | undefined;
    const observed: Partial<Record<Role, ImportProfile>> = {};
    const matched = new Set<Role>();
    const members: Layer[] = [
        { name: "Android capture", check() { release = beginAudit(print ? "audited" : "reviewed"); } },
        { name: "NDK r29 LLVM tools", check() {
            if (!release) throw new Blocked("Android capture is unavailable");
            const { bin } = release.environment;
            tools = { readelf: resolve(bin, "llvm-readelf"), objdump: resolve(bin, "llvm-objdump") };
        } },
        { name: "reviewed profile", check() {
            if (print) throw new Blocked("candidate only; independent review required");
            if (!release) throw new Blocked("Android capture is unavailable");
            let parsed: Reference;
            try { parsed = JSON.parse(readFileSync(resolve(ROOT, PROFILE), "utf8")) as Reference; }
            catch (error) { throw new Blocked(`${PROFILE} is unreadable: ${error instanceof Error ? error.message : String(error)}`); }
            profile = selectPair(parsed, release.environment.host);
        } },
        { name: "complete Android ELF pair", check() {
            if (!tools) throw new Blocked("NDK LLVM tools are unavailable");
            if (!release) throw new Blocked("Android capture is unavailable");
            const pair: Partial<Record<Role, ImportProfile>> = {};
            for (const role of ROLES) pair[role] = observe(tools, release.bytes[role]);
            release.recheck();
            Object.assign(observed, pair);
            if (print) throw new Blocked("candidate only; independent review required");
        } },
        ...ROLES.map((role): Layer => ({ name: role, check() {
            if (!observed[role]) throw new Blocked("missing complete Android ELF pair");
            if (print) throw new Blocked("candidate only; independent review required");
            if (!profile) throw new Blocked("the reviewed profile is unavailable");
            compare(role, observed[role]!, profile.roles[role]);
            matched.add(role);
        } })),
        { name: "accepted release pair", check() {
            if (print || !release || matched.size !== ROLES.length) throw new Blocked("both reviewed roles required");
            release.complete("accepted");
        } },
    ];
    layers("elf-imports", members);
    if (print && ROLES.every((role) => observed[role])) {
        const roles = {} as ProfileFile["roles"];
        for (const role of ROLES) roles[role] = { ...observed[role]!, role, reviewed: false, reviewedFrom: null };
        const candidate: ProfileFile = { schemaVersion: 1, ndk: release!.environment.ndk, roles };
        release!.recheck();
        console.log(JSON.stringify(candidate, null, 2));
    }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) gate();
