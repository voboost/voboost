import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { after, test as runTest } from "node:test";

import { createHash } from "node:crypto";
import { Blocked, ROOT, HOSTS, REVIEWED_FROM, parseHost } from "./lib.ts";
import { hostRecords, fixture, tree, REGISTRY_PACKAGES, WORKSPACE } from "./cargo-fixture.ts";
import {
    DECLARATION_MUTATIONS, PROFILE, REGISTRY, TARGET, TOOLCHAIN,
    auditArtifacts, auditDeclarationRegressions, auditDeclarations, auditFeatureProperties,
    auditProfile, auditResolveGraph, buildProfile, parseLock, parseTree,
    productionClosure,
} from "./test-no-network-client.ts";
import type { CargoMetadata, CargoPackage, DepKind } from "./test-no-network-client.ts";
import { ROLES, compare, selectPair, parseDynamicSymbols, parseFileHeader, parseNeeded, parsePltCalls } from "./check-elf-imports.ts";
import type { ImportProfile, Reference, RoleProfile } from "./check-elf-imports.ts";

const completed = new Set<string>();
function test(name: string, check: () => void): void {
    runTest(name, () => {
        check();
        completed.add(name);
    });
}
after(() => assert.equal(completed.size, process.env.VOBOOST_TEST_CARGO_METADATA ? 12 : 11,
    "incomplete policy detector suite"));

test("the declared daemon inventory is exact and every single mutation is refused", () => {
    const { metadata } = fixture();
    auditDeclarations(structuredClone(metadata.packages), WORKSPACE);
    assert.equal(new Set(DECLARATION_MUTATIONS.map(([name]) => name)).size, 33);
    auditDeclarationRegressions(metadata.packages, WORKSPACE);
    const daemon = metadata.packages[0];
    daemon.targets = daemon.targets.filter((target) => target.name !== "voboost-inject");
    assert.throws(() => auditDeclarations(metadata.packages, WORKSPACE), /missing or ambiguous daemon binary voboost-inject/);
});

test("Cargo.lock is read by package identity only", () => {
    const lock = parseLock(readFileSync(resolve(ROOT, "Cargo.lock"), "utf8"));
    assert.equal(lock.filter((item) => item.name === "voboost-daemon" && item.source === null).length, 1);
    for (const [name, version] of Object.entries({
        "ed25519-dalek": "3.0.0", "curve25519-dalek": "5.1.0", sha2: "0.11.3", serde_json: "1.0.157",
    })) {
        assert.deepEqual(lock.filter(item => item.name === name).map(item => item.version), [version]);
    }
    assert.throws(() => parseLock('[[package]]\nname = "x"\n'), /lacks a name or version/u);
});

test("the live resolve admits the closed first-party graph and names each bypass", () => {
    const { metadata, lock } = fixture();
    const closure = productionClosure(metadata);
    assert.ok(closure.size > 10);
    assert.ok(!closure.has(metadata.packages.find((item) => item.name === "tempfile")!.id));
    auditResolveGraph(metadata, lock);
    const bypass = (edit: (value: CargoMetadata, names: Record<string, CargoPackage>) => void, expected: RegExp) => {
        const value = structuredClone(metadata);
        const names = Object.fromEntries(value.packages.map((item) => [item.name, item])) as Record<string, CargoPackage>;
        edit(value, names);
        assert.throws(() => auditResolveGraph(value, lock), expected);
    };
    const edge = (value: CargoMetadata, from: CargoPackage, to: CargoPackage, kinds: DepKind[] | null) =>
        value.resolve.nodes.find((node) => node.id === from.id)!.deps.push({ name: to.name, pkg: to.id, dep_kinds: kinds });
    bypass((value, names) => {
        value.resolve.nodes = value.resolve.nodes.filter((node) => node.id !== names.reqwest.id);
        edge(value, names.serde, names.reqwest, [{ kind: null, target: null }]);
    }, /resolve lacks node/u);
    bypass((value, names) => {
        edge(value, names.serde, names.reqwest, [{ kind: null, target: null }]);
    }, /network client reqwest is reachable/u);
    bypass((_value, names) => { names["voboost-shared"].source = REGISTRY; }, /first-party voboost-shared resolves outside/u);
    bypass((value, names) => {
        value.resolve.nodes.push({ id: `${REGISTRY}#serde@1.0.1`, features: [], deps: [] });
        value.packages.push({ ...names.serde, id: `${REGISTRY}#serde@1.0.1`, version: "1.0.1" });
        value.resolve.nodes.find((node) => node.id === names["voboost-qconn"].id)!.deps[0].pkg = `${REGISTRY}#serde@1.0.1`;
    }, /serde 1\.0\.1 .* outside Cargo\.lock/u);
    bypass((value, names) => {
        const id = "another-serde-id";
        value.packages.push({ ...names.serde, id });
        value.resolve.nodes.push({ id, features: [], deps: [] });
        edge(value, names.libc, value.packages.at(-1)!, [{ kind: null, target: null }]);
    }, /second package id for serde/u);
    bypass((value, names) => edge(value, names.serde, names.tempfile, [{ kind: null, target: null }]), /dev dependency tempfile reached/u);
    bypass((value, names) => {
        const shared = value.resolve.nodes.find((node) => node.id === names["voboost-shared"].id)!;
        shared.deps = shared.deps.filter((item) => item.name !== "voboost-contract");
    }, /voboost-shared first-party edges differ: /u);
    bypass((_value, names) => { names.nix.version = "0.28.0"; }, /nix 0\.28\.0 .* is outside Cargo\.lock/u);
    bypass((value, names) => edge(value, names.libc, names.reqwest, null), /dependency reqwest of .* lacks resolved kinds/u);
    bypass((value) => { value.resolve.root = value.packages[1].id; }, /root is not voboost-daemon/u);
});

test("Cargo depth and comma features reject incomplete input", () => {
    assert.deepEqual(tree()[2].features, ["alloc", "signature", "zeroize"]);
    assert.throws(() => parseTree(""), Blocked);
    assert.throws(() => parseTree("0serde v1.0|derive,"), /did not parse completely/);
    assert.throws(() => parseTree("1serde v1.0|"), /depth-0/);
    assert.throws(() => parseTree("0serde v1.0"), /separator/);
});

test("production, host and dev units are reviewed independently of workspace features", () => {
    const { metadata } = fixture();
    const profile = () => buildProfile(metadata, tree(), tree(true), "host", metadata, tree(), tree(true));
    const actual = profile();
    assert.throws(() => auditProfile(actual, actual), Blocked);
    const reviewed = { ...structuredClone(actual), reviewed: true, reviewedFrom: "fixture" };
    auditProfile(actual, reviewed);
    assert.throws(() => auditProfile(actual, { ...reviewed, hosts: {} }), Blocked);
    for (const key of ["android", "androidDev"] as const) {
        const changed = profile();
        changed[key].units.pop();
        assert.throws(() => auditProfile(changed, reviewed), /differs from reviewed/);
    }
    for (const feature of ["default", "pem", "pkcs8"]) {
        const changed = tree();
        changed[2].features.push(feature);
        assert.throws(() => buildProfile(metadata, changed, tree(true), "host", metadata, tree(), tree(true)), new RegExp(`feature ${feature} reached production`));
    }
    for (const feature of ["socket", "net"]) {
        assert.throws(() => auditFeatureProperties({ ...actual.android.features, nix: [feature] }), /nix feature/);
    }
    const noPem = tree(true).map(entry => ({ ...entry, features: entry.features.filter(f => f !== "pem") }));
    assert.throws(() => buildProfile(metadata, tree(), noPem, "host", metadata, tree(), tree(true)), /dev edge lacks pem/);
    const id = (name: string) => metadata.packages.find((item) => item.name === name)!.id;
    metadata.resolve.nodes.find((node) => node.id === id("voboost-shared"))!.deps.push({
        name: "nix", pkg: id("nix"), dep_kinds: [{ kind: null, target: 'cfg(target_os = "android")' }],
    });
    assert.throws(() => auditProfile(profile(), reviewed), /Android graph differs/);
});

test("locked resolve alternatives stay distinct from selected production and dev units", () => {
    const { metadata, lock } = fixture();
    const reached = auditResolveGraph(metadata, lock);
    const profile = (production = tree()) => buildProfile(metadata, production, tree(true), "host", metadata, tree(), tree(true));
    const actual = profile();
    const reviewed = { ...structuredClone(actual), reviewed: true, reviewedFrom: "fixture" };
    assert.deepEqual(actual.android.units.map(u => JSON.parse(u)).filter(([p]) => p.at(-1) === "anyhow")
        .map(([, kinds, side]) => [kinds, side]), [[["build"], "host"], [["normal"], "target"]]);
    assert.throws(() => profile(tree().slice(0, -1)), /incomplete Cargo tree/);
    assert.throws(() => auditProfile({ ...actual, hosts: { "x86_64-unknown-linux-gnu": actual.hosts.host } }, reviewed), Blocked);
    const linux = "x86_64-unknown-linux-gnu";
    const linuxProfile = buildProfile(metadata, tree(), tree(true), linux, metadata, tree(), tree(true));
    assert.deepEqual(linuxProfile.hosts[linux].production.features["syn@3.0.3"], ["derive"]);
    const wrongSyn = tree().map(item => item.name === "syn" ? { ...item, version: "2.0.119" } : item);
    const wrongGraph = structuredClone(metadata);
    const derive = wrongGraph.resolve.nodes.find(node => node.id.includes("#serde_derive@"))!;
    derive.deps.find(edge => edge.name === "syn")!.pkg = `${REGISTRY}#syn@2.0.119`;
    assert.throws(() => buildProfile(metadata, tree(), tree(true), linux, wrongGraph, wrongSyn, tree(true)), /unexpected Linux syn/);
    assert.deepEqual(actual.android.features.bitflags, []);
    assert.deepEqual(actual.androidDev.features.bitflags, ["std"]);
    for (const [name, version] of [["bitflags", "2.13.1"], ["syn", "3.0.3"]]) {
        const alternatives = metadata.packages.filter((item) => item.name === name && reached.has(item.id));
        assert.equal(alternatives.length, 2);
        for (const selected of [actual.android, actual.androidDev])
            assert.deepEqual(selected.packages.filter((item) => item.name === name).map((item) => item.version), [version]);
        const old = alternatives.find((item) => item.version !== version)!;
        assert.throws(() => auditResolveGraph(metadata, lock.filter((item) => item.name !== name || item.version !== old.version)), /outside Cargo.lock/);
        const missing = tree().filter((entry) => entry.name !== name);
        assert.throws(() => auditProfile(profile(missing), reviewed), /Android production differs/);
        const extra = tree();
        extra.push({ depth: 1, name: "log", version: REGISTRY_PACKAGES.log, decoration: null, features: [] },
            { depth: 2, name, version: old.version, decoration: null, features: [] });
        assert.throws(() => profile(extra), new RegExp(`second id for ${name}`));
    }
    assert.throws(() => profile([...tree(), tree(true).at(-1)!]), /unresolved tree edge .*tempfile/);
    const node = (name: string, version?: string) => {
        const pkg = metadata.packages.find((item) => item.name === name && (!version || item.version === version))!;
        return metadata.resolve.nodes.find((item) => item.id === pkg.id)!;
    };
    const older = node("syn", "2.0.119");
    older.deps.push({ name: "quote", pkg: node("quote").id, dep_kinds: [{ kind: null, target: null }] });
    const before = { ...profile(), reviewed: true, reviewedFrom: "fixture" };
    node("syn", "3.0.3").deps.push(older.deps.pop()!);
    assert.throws(() => auditProfile(profile(), before), /Android graph differs/);
    node("syn", "3.0.3").deps.pop();
    node("tempfile").deps.pop();
    assert.throws(() => auditProfile(profile(), reviewed), /Android graph differs/);
});

test("artifact evidence requires exact features, identities and both roles", () => {
    const { metadata } = fixture();
    const profile = buildProfile(metadata, tree(), tree(true), "host", metadata, tree(), tree(true)).android;
    const target = resolve(ROOT, "alternate-android-output");
    const log = (role: string, omit?: string) => {
        const records = profile.packages.filter((p) => !["serde_derive", "syn", omit].includes(p.name)).map(({ name, version }) => {
            const pkg = metadata.packages.find((item) => item.name === name && item.version === version)!;
            const binary = name === "voboost-daemon";
            const file = resolve(target, TARGET, "release", binary ? role : name);
            return JSON.stringify({ reason: "compiler-artifact", package_id: pkg.id, fresh: role !== ROLES[0] && !binary, features: profile.features[name],
                target: binary ? { name: role, kind: ["bin"] } : pkg.targets[0],
                executable: binary ? file : null, filenames: [file], profile: { test: false } });
        });
        records.push(...hostRecords(metadata, target), JSON.stringify({ reason: "build-finished", success: true }));
        return records.join("\n");
    };
    const daemon = log("voboost-daemon");
    const check = (inject: string, first = daemon) => auditArtifacts({ "voboost-daemon": first, "voboost-inject": inject },
        { ...metadata, target_directory: target }, profile, "alternate-android-output");
    const inject = log("voboost-inject");
    check(inject);
    assert.throws(() => check(inject.replace('"fresh":false', '"fresh":true')), /wrong executable/);
    assert.throws(() => check(inject.replace('"fresh":false,', '')), /wrong executable/);
    assert.throws(() => check(daemon, inject.replaceAll('"fresh":true', '"fresh":false')), /wrong executable/);
    assert.throws(() => check(inject.replaceAll(target, resolve(ROOT, "target"))), /mixed release paths/);
    assert.throws(() => check(inject, daemon.replaceAll(target, `${target}-old`)), /mixed release paths/);
    assert.throws(() => check(inject.replaceAll("/release/", "/release/../release/")), /mixed release paths/);
    const extra = inject.split("\n")[0].replaceAll(target, `${target}-old`);
    assert.throws(() => check(`${extra}\n${inject}`), /mixed release paths/);
    assert.throws(() => check(""), /incomplete/);
    assert.throws(() => check(log("voboost-inject", "nix")), /incomplete/);
    assert.throws(() => check(log("voboost-inject", "bitflags")), /incomplete/);
    const unit = JSON.parse(inject.split("\n").find((line) => line.includes("#bitflags@"))!);
    assert.throws(() => check(`${JSON.stringify(unit)}\n${inject}`), /unexpected release unit/);
    const nested = resolve(target, TARGET, "cache");
    const hosts = hostRecords(metadata, target);
    assert.throws(() => check(inject, daemon.replace(hosts[0], hosts[0].replace('"fresh":false', '"fresh":true'))), /cached/);
    for (const row of hosts) {
        assert.throws(() => check(inject.replace(row, "")), /incomplete/);
        assert.throws(() => check(inject.replace(row, row + "\n" + row)), /unexpected/);
    }
    assert.throws(() => check(inject.replace(hosts.join("\n"), "")), /incomplete/);
    assert.throws(() => check(inject.replace(hosts[0], hosts[0].replace('"std"', '"extra"'))), /unexpected/);
    assert.throws(() => check(inject.replace(hosts[0], hosts[0].replace("/release/", "/aarch64-linux-android/release/"))), /unexpected/);
    auditArtifacts({ "voboost-daemon": daemon.replaceAll(target, nested),
        "voboost-inject": inject.replaceAll(target, nested) }, { ...metadata, target_directory: nested }, profile, nested);
    for (const kind of [["lib", "custom-build"], ["lib", "bin"], "lib", ["custom-build"]]) {
        const mixed = { ...unit, target: { ...unit.target, kind } };
        assert.throws(() => check(inject.replace(JSON.stringify(unit), JSON.stringify(mixed))), /foreign library target/);
    }
    for (const kind of [["bin", "custom-build"], ["bin", "lib"], "bin"])
        assert.throws(() => check(inject.replace('["bin"]', JSON.stringify(kind))), /wrong executable/);
    const outside = { ...unit, filenames: [resolve(target, "debug/deps/libhost.rlib")] };
    assert.throws(() => check(`${JSON.stringify(outside)}\n${inject}`), /mixed release paths/);
    const alias = { ...unit, filenames: [resolve(target, TARGET, "release", "voboost-daemon")] };
    assert.throws(() => check(inject.replace(JSON.stringify(unit), JSON.stringify(alias))), /foreign library target/);
    for (const other of ["bitflags@1.3.2", "syn@3.0.3", "reqwest@0.12.24"]) {
        const foreign = { ...unit, package_id: `${REGISTRY}#${other}` };
        assert.throws(() => check(`${JSON.stringify(foreign)}\n${inject}`), /unexpected release unit/);
    }
    assert.throws(() => check(log("voboost-daemon")), /wrong executable/);
    assert.throws(() => check(inject.replace('"zeroize"', '"zeroize","pem"')), /unexpected release unit/);
    assert.throws(() => check(inject.replaceAll("/release/", "/debug/")), /incomplete/);
    assert.throws(() => check(inject.replace('"success":true', '"success":false')), /build failed/);
});

const header = (type = "DYN (Position-Independent Executable file)", machine = "AArch64", class_ = "ELF64") => `ELF Header:\n  Magic:   7f 45 4c 46 02 01 01 00 00 00 00 00 00 00 00 00\n  Class:                             ${class_}\n  Data:                              2's complement, little endian\n  Type:                              ${type}\n  Machine:                          ${machine}\n`;
const DYNAMIC = "Dynamic section at offset 0x3d8 contains 4 entries:\n  Tag                Type              Name/Value\n 0x0000000000000001 (NEEDED)            Shared library: [liblog.so]\n 0x0000000000000001 (NEEDED)            Shared library: [libc.so]\n 0x000000000000001e (FLAGS)              BIND_NOW\n 0x0000000000000000 (NULL)               0x0\n";
const SYMBOLS = "Symbol table '.dynsym' contains 5 entries:\n   Num:    Value          Size Type    Bind   Vis       Ndx Name\n     0: 0000000000000000     0 NOTYPE  LOCAL  DEFAULT   UND \n     1: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND __errno@LIBC\n     2: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND connect@LIBC\n     3: 0000000000000000     0 NOTYPE  WEAK   DEFAULT   UND __cxa_thread_atexit_impl\n     4: 0000000000000000     0 FUNC    GLOBAL DEFAULT   UND socket@LIBC\n";
const PLT = " Disassembly of section .text:\n 0000000000010000 <.text>:\n  10000:\tfd 7b bf a9 \tstp\tx29, x30, [sp, #-0x10]!\n  10004:\t97ffff9a \tbl\t0x11000 <connect@plt>\n  10008:\t97ffff9e \tbl\t0x11010 <socket@plt>\n  1000c:\t14000005 \tb\t0x11000 <connect@plt>\n  10010:\tfd 7b c1 a8 \tldp\tx29, x30, [sp], #0x10\n";
const OBSERVED: ImportProfile = {
    bindings: ["__errno", "connect", "socket"].map(name => ({ name, versionIndex: 2, provider: "libc.so" })),
    needed: ["libc.so", "liblog.so"],
    undefined: [
        { name: "__cxa_thread_atexit_impl", version: null, bind: "WEAK" }, { name: "__errno", version: "LIBC", bind: "GLOBAL" },
        { name: "connect", version: "LIBC", bind: "GLOBAL" }, { name: "socket", version: "LIBC", bind: "GLOBAL" },
    ],
    pltCalls: { connect: 2, socket: 1 },
    pltSites: {
        stubs: [{ name: "connect", address: "11000" }, { name: "socket", address: "11010" }],
        calls: [
            { name: "connect", site: "10004", target: "11000", opcode: "bl" },
            { name: "socket", site: "10008", target: "11010", opcode: "bl" },
            { name: "connect", site: "1000c", target: "11000", opcode: "b" },
        ],
    },
};
const REVIEWED: RoleProfile = { ...structuredClone(OBSERVED), role: "voboost-daemon", reviewed: true, reviewedFrom: "fixture" };

test("ELF header, DT_NEEDED, dynamic symbols and PLT sites parse the NDK r29 output completely", () => {
    assert.deepEqual(parseFileHeader(header()), { class: "ELF64", data: "2's complement, little endian", type: "DYN", machine: "AArch64" });
    assert.deepEqual(parseNeeded(DYNAMIC), ["libc.so", "liblog.so"]);
    assert.deepEqual(parseDynamicSymbols(SYMBOLS), OBSERVED.undefined);
    assert.deepEqual(parsePltCalls(PLT), { connect: 2, socket: 1 });
    assert.throws(() => parseNeeded(DYNAMIC.replace("Shared library: [libc.so]", "Shared library: libc.so")), /DT_NEEDED entry did not parse/u);
    assert.throws(() => parseDynamicSymbols(SYMBOLS.split("\n").slice(0, -2).join("\n")), /declares 5 entries but 4 parsed/u);
    assert.throws(() => parseDynamicSymbols(SYMBOLS.replace("UND __errno@LIBC", "UND __errno@LIBC private")), /symbol name did not parse/u);
    assert.throws(() => parsePltCalls("nothing"), /no PLT stub/u);
    assert.throws(() => parseFileHeader(header().replace("  Machine:", "  Arch:")), /lacks Machine/u);
});

test("each role equals its own reviewed import profile; missing, empty or foreign evidence never passes", () => {
    compare("voboost-daemon", OBSERVED, REVIEWED);
    assert.throws(() => compare("voboost-daemon", OBSERVED, null), Blocked);
    assert.throws(() => compare("voboost-daemon", OBSERVED, { ...REVIEWED, reviewed: false }), Blocked);
    assert.throws(() => compare("voboost-daemon", OBSERVED, { ...REVIEWED, needed: [], undefined: [] }), /reviewed profile is empty/u);
    assert.throws(() => compare("voboost-daemon", OBSERVED, { ...REVIEWED, reviewedFrom: null }), /does not name/u);
    for (const symbol of ["getaddrinfo", "gethostbyname", "execve", "posix_spawn", "system", "dlopen", "dlsym", "socketpair", "bind"]) {
        assert.throws(() => compare("voboost-daemon", { ...OBSERVED, undefined: [...OBSERVED.undefined, { name: symbol, version: "LIBC", bind: "GLOBAL" }] }, REVIEWED), new RegExp(`unexpected .*GLOBAL ${symbol}@LIBC`));
    }
    assert.throws(() => compare("voboost-daemon", { ...OBSERVED, needed: [...OBSERVED.needed, "libssl.so"] }, REVIEWED), /DT_NEEDED: missing \[\], unexpected \[libssl\.so\]/u);
    assert.throws(() => compare("voboost-daemon", { ...OBSERVED, undefined: OBSERVED.undefined.map((item) => item.bind === "WEAK" ? { ...item, bind: "GLOBAL" as const } : item) }, REVIEWED), /missing \[WEAK __cxa_thread_atexit_impl\], unexpected \[GLOBAL __cxa_thread_atexit_impl\]/u);
    assert.throws(() => compare("voboost-daemon", { ...OBSERVED, pltCalls: { connect: 3, socket: 1 } }, REVIEWED), /PLT call sites: missing \[connect=2\], unexpected \[connect=3\]/u);
    const inject: RoleProfile = { ...structuredClone(REVIEWED), undefined: [...REVIEWED.undefined, { name: "ptrace", version: "LIBC", bind: "GLOBAL" }] };
    assert.throws(() => compare("voboost-inject", OBSERVED, inject), /voboost-inject undefined symbols: missing \[GLOBAL ptrace@LIBC\]/u);
    assert.throws(() => compare("voboost-daemon", { ...OBSERVED, undefined: [...OBSERVED.undefined, { name: "ptrace", version: "LIBC", bind: "GLOBAL" }] }, REVIEWED), /voboost-daemon undefined symbols: missing \[\], unexpected \[GLOBAL ptrace@LIBC\]/u);
});

test("Cargo verbose output must identify exactly one supported native host", () => {
    for (const [platform, arch, host] of [["darwin", "arm64", HOSTS[1]], ["linux", "x64", HOSTS[0]]]) {
        const text = "cargo 1.98.0 (build)\nrelease: 1.98.0\nhost: " + host;
        assert.equal(parseHost(text, platform, arch), host);
        for (const other of [text + "\nhost: " + host, text.replace(host, "unknown"), text.replace("1.98.0", "1.98.0-dev")])
            assert.throws(() => parseHost(other, platform, arch));
        assert.throws(() => parseHost(text, platform, "other"));
    }
});

test("both approved pairs reconstruct exactly the independently reviewed v1 candidates", () => {
    const cargo = JSON.parse(readFileSync(resolve(ROOT, PROFILE), "utf8"));
    const elf: Reference = JSON.parse(readFileSync(resolve(ROOT, "tools/elf-import-profile.json"), "utf8"));
    const digest = (value: unknown) => createHash("sha256").update(JSON.stringify(value, null, 2) + "\n").digest("hex");
    const candidate = { reviewed: false, reviewedFrom: null };
    assert.equal(cargo.reviewed, true);
    assert.equal(cargo.reviewedFrom, REVIEWED_FROM);
    assert.deepEqual(Object.keys(cargo.hosts).sort(), [...HOSTS].sort());
    for (const [host, cargoHash, elfHash] of [
        [HOSTS[0], "a8307723f2fde056c65220d852efab1c4a3d0274035677532b447431aa84db4a", "5a9fd482d52fa7ba761dad05aeebbc629391c6d6f087be19f2bdc2f1a5e36647"],
        // Darwin ELF: reviewedFrom is the historical baseline tree c332e39d8a8ce8209e8ce528ba345f90f19071bb,
        // not the source of the updated voboost-inject. Reproduced on tree ae2511445d6f1dcf4c9ec3c327e477bc247718a0
        // (0c4af36d and 7a6c614b), ELF SHA-256 b454b34af25abf14e5aaf8d3a4d856778469c638572b2b8d06e0e7e391cd4670.
        // Independently verified against 5a9c4646: two libinjector.a format strings added 3 bytes plus 61 of padding.
        // Only 157 PLT stub addresses and 3700 site/target pairs moved by 64 bytes; daemon unchanged.
        [HOSTS[1], "a2a32a77d03398afbf94e58a8b4697c80c5f926940a574eb3d81ac6bb0f7cee5", "4007e1dc827e5434a28af31eae252b9216de2f30611e2342606ef4eabb336c5b"],
    ] as const) {
        const actual = { ...cargo, ...candidate, hosts: { [host]: cargo.hosts[host] } };
        auditProfile(actual, cargo);
        assert.equal(digest(actual), cargoHash);
        const { roles } = structuredClone(selectPair(elf, host));
        for (const role of ROLES) {
            compare(role, roles[role], elf.hosts[host].roles[role]);
            const foreign = elf.hosts[host === HOSTS[0] ? HOSTS[1] : HOSTS[0]].roles[role];
            assert.throws(() => compare(role, foreign, roles[role]));
            Object.assign(roles[role], candidate);
        }
        assert.equal(digest({ schemaVersion: 1, ndk: elf.ndk, roles }), elfHash);
    }
    for (const change of [
        (p: any) => p.schemaVersion = 1, (p: any) => p.ndk = "29.0.1",
        (p: any) => p.hosts.other = {}, (p: any) => delete p.hosts[HOSTS[1]],
        (p: any) => delete p.hosts[HOSTS[0]].roles[ROLES[1]], (p: any) => p.hosts[HOSTS[0]].roles.extra = {},
        (p: any) => p.hosts[HOSTS[0]].roles[ROLES[0]].role = ROLES[1],
        (p: any) => p.hosts[HOSTS[1]].roles[ROLES[1]].reviewedFrom = "0".repeat(40),
        (p: any) => p.hosts[HOSTS[1]].roles[ROLES[1]].reviewed = false,
    ]) {
        const changed = structuredClone(elf);
        change(changed);
        assert.throws(() => selectPair(changed, HOSTS[0]));
    }
});

// A retained read-only metadata capture exercises the parsers without the Cargo
// slot. It is bound to this tree; the ordinary gate reads the live graph.
if (process.env.VOBOOST_TEST_CARGO_METADATA) {
    const retained = JSON.parse(readFileSync(process.env.VOBOOST_TEST_CARGO_METADATA, "utf8")) as CargoMetadata;
    test("retained Cargo metadata of this tree matches the closed inventory and graph", () => {
        assert.equal(resolve(retained.workspace_root), ROOT, "the capture belongs to another tree");
        auditDeclarationRegressions(retained.packages, retained.workspace_root);
        auditResolveGraph(retained, parseLock(readFileSync(resolve(ROOT, "Cargo.lock"), "utf8")));
    });
}
