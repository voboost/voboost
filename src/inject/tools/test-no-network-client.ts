#!/usr/bin/env node

// Effective Cargo authority of the two shipped daemon roles. The gate reads the
// live offline resolve; it never infers a client from source text, and a missing
// toolchain, cache or reviewed profile is reported, never counted as a pass.

import { spawnSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { Blocked, ROOT, layers, cargoHost, HOSTS, REVIEWED_FROM, TOOLCHAIN } from "./lib.ts";
import { artifactDirectory, exactKind, ROLES, targetDirectory } from "./android-artifacts.ts";
import type { Role } from "./android-artifacts.ts";
import { beginAudit, openRelease } from "./release-units.ts";

export const TARGET = "aarch64-linux-android";
export { TOOLCHAIN };
export const PROFILE = "tools/no-network-cargo-profile.json";
export const REGISTRY = "registry+https://github.com/rust-lang/crates.io-index";
/** First-party path packages by the directory they own inside the workspace. */
const FIRST_PARTY: Record<string, string> = {
    "voboost-contract": "contract",
    "voboost-shared": "shared",
    "voboost-qconn": "common/qconn",
    "voboost-contract-core": "common/contracts",
};
/** First-party edges the daemon production closure must contain, by declaring package. */
const FIRST_PARTY_EDGES: Record<string, string[]> = {
    "voboost-daemon": ["voboost-contract", "voboost-shared", "voboost-qconn"],
    "voboost-shared": ["voboost-contract"],
    "voboost-contract": ["voboost-contract-core"],
    "voboost-qconn": ["voboost-contract-core"],
    "voboost-contract-core": [],
};
/** Generic network clients: a reachable instance is a violation regardless of features. */
const CLIENTS = [
    "reqwest", "hyper", "ureq", "surf", "tonic", "isahc", "attohttpc", "curl", "curl-sys",
    "libcurl-sys", "tokio", "mio", "socket2", "h2", "tungstenite", "openssl", "openssl-sys",
    "rustls", "native-tls",
];

export type DependencyKind = "normal" | "build" | "dev";
export type CargoDependency = {
    name: string;
    source: string | null;
    req: string;
    kind: DependencyKind | null;
    rename: string | null;
    optional: boolean;
    uses_default_features: boolean;
    features: string[];
    target: string | null;
    path?: string;
};
export type CargoPackage = {
    name: string;
    version: string;
    id: string;
    source: string | null;
    manifest_path: string;
    targets: { name: string; kind: string[] }[];
    dependencies: CargoDependency[];
};
export type DepKind = { kind: DependencyKind | null; target: string | null };
export type CargoResolveNode = {
    id: string;
    features: string[];
    deps: Array<{ name: string; pkg: string; dep_kinds: DepKind[] | null }>;
};
export type CargoMetadata = {
    workspace_root: string;
    target_directory?: string;
    packages: CargoPackage[];
    resolve: { root: string | null; nodes: CargoResolveNode[] };
};
export type LockPackage = { name: string; version: string; source: string | null };
export type TreeEntry = { depth: number; name: string; version: string; decoration: string | null; features: string[] };
export type ProfilePackage = { name: string; version: string; source: string | null };
export type TreeProfile = { packages: ProfilePackage[]; features: Record<string, string[]>; units: string[] };
export type CargoProfile = {
    schemaVersion: 1;
    reviewed: boolean;
    target: string;
    toolchain: string;
    /** Source revision whose offline resolve was reviewed for this profile. */
    reviewedFrom: string | null;
    android: TreeProfile;
    androidDev: TreeProfile;
    graph: string[];
    hosts: Record<string, { production: TreeProfile; dev: TreeProfile; graph: string[] }>;
};

const EXPECTED: Record<DependencyKind, Record<string, string[]>> = {
    normal: {
        anyhow: [],
        "ed25519-dalek": ["alloc", "zeroize"],
        env_logger: [],
        hex: [],
        libc: [],
        log: [],
        nix: ["fs", "process", "ptrace", "signal", "user"],
        semver: [],
        serde: ["derive"],
        serde_json: [],
        sha2: [],
        "voboost-contract": [],
        "voboost-shared": [],
        "voboost-qconn": [],
    },
    build: { anyhow: [] },
    dev: { "ed25519-dalek": ["alloc", "zeroize", "pkcs8", "pem"], tempfile: [] },
};
// Dalek 3 removed std. Keep alloc + zeroize, without the default fast tables;
// use its SHA-2 family directly, without additional default features.
const EXPECTED_DEFAULT_FEATURES: Record<string, boolean> = { "ed25519-dalek": false, sha2: false };
/** Version requirements that are part of the closed declaration. */
const EXPECTED_REQUIREMENTS: Record<string, string> = {
    "voboost-qconn": "=1.0.0", "ed25519-dalek": "=3.0.0", sha2: "=0.11.3",
};

function sorted(values: string[]): string[] {
    return [...new Set(values)].sort();
}

/** Minimal `Cargo.lock` reader: every `[[package]]` with its name, version and source. */
export function parseLock(text: string): LockPackage[] {
    const packages: LockPackage[] = [];
    for (const line of text.split("\n")) {
        if (line === "[[package]]") {
            packages.push({ name: "", version: "", source: null });
            continue;
        }
        const current = packages.at(-1);
        if (!current) continue;
        const field = /^(name|version|source) = "([^"]*)"$/.exec(line);
        if (!field) continue;
        if (field[1] === "name") current.name = field[2];
        else if (field[1] === "version") current.version = field[2];
        else current.source = field[2];
    }
    if (packages.some((item) => !item.name || !item.version)) throw new Error("Cargo.lock package lacks a name or version");
    return packages;
}

/** Declarations only (`cargo metadata --no-deps` scope): exact inventory, source, target and features. */
export function auditDeclarations(packages: CargoPackage[], workspaceRoot: string): void {
    const daemon = packages.find((item) => item.name === "voboost-daemon");
    if (!daemon) throw new Error("daemon package missing from Cargo metadata");
    if (daemon.source !== null || resolve(dirname(daemon.manifest_path)) !== resolve(workspaceRoot, "daemon"))
        throw new Error("daemon must be the workspace package under daemon/");
    if (resolve(workspaceRoot) !== ROOT || packages.filter((p) => p.name === daemon.name).length !== 1)
        throw new Error("ambiguous daemon or foreign workspace");
    for (const role of ROLES) {
        const matches = daemon.targets.filter((target) => target.name === role);
        if (matches.length !== 1 || !exactKind(matches[0].kind, "bin"))
            throw new Error(`missing or ambiguous daemon binary ${role}`);
    }
    if (daemon.dependencies.some((d) => ![null, "build", "dev"].includes(d.kind))) throw new Error("unknown dependency kind");
    const seen = new Set<string>();
    for (const kind of ["normal", "build", "dev"] as const) {
        const actual = daemon.dependencies.filter((item) => (item.kind ?? "normal") === kind);
        const names = actual.map((item) => item.name).sort();
        for (const name of names) {
            const key = `${kind}.${name}`;
            if (seen.has(key)) throw new Error(`duplicate ${kind} dependency ${name}`);
            seen.add(key);
        }
        if (JSON.stringify(names) !== JSON.stringify(Object.keys(EXPECTED[kind]).sort()))
            throw new Error(`${kind} dependency inventory differs: ${names.join(", ")}`);
        for (const dependency of actual) {
            const firstParty = dependency.name.startsWith("voboost-");
            const requirement = EXPECTED_REQUIREMENTS[dependency.name];
            if (dependency.target !== null) throw new Error(`${kind}.${dependency.name} is target-specific`);
            if (dependency.rename !== null || dependency.optional !== false)
                throw new Error(`${kind}.${dependency.name} uses unsupported indirection`);
            if (requirement !== undefined && dependency.req !== requirement)
                throw new Error(`${kind}.${dependency.name} requirement must be ${requirement}, got ${dependency.req}`);
            if (dependency.uses_default_features !== (EXPECTED_DEFAULT_FEATURES[dependency.name] ?? true))
                throw new Error(`${kind}.${dependency.name} default features differ`);
            if (firstParty) {
                const owned = FIRST_PARTY[dependency.name];
                if (owned === undefined) throw new Error(`${kind}.${dependency.name} is not an owned first-party package`);
                if (dependency.source !== null || dependency.path === undefined || resolve(workspaceRoot, dependency.path) !== resolve(workspaceRoot, owned))
                    throw new Error(`${kind}.${dependency.name} must resolve to the exact first-party path ${owned}`);
            } else if (dependency.source !== REGISTRY) {
                throw new Error(`${kind}.${dependency.name} must come from ${REGISTRY}`);
            }
            if (JSON.stringify([...dependency.features].sort()) !== JSON.stringify(sorted(EXPECTED[kind][dependency.name])))
                throw new Error(`${kind}.${dependency.name} features differ`);
        }
    }
}

type Mutate = (packages: CargoPackage[]) => void;
type Mutation = [name: string, refusal: string, mutate: Mutate];
function dependency(packages: CargoPackage[], name: string, kind: DependencyKind): CargoDependency {
    const found = packages.find((item) => item.name === "voboost-daemon")!.dependencies.find((item) => item.name === name && (item.kind ?? "normal") === kind);
    if (!found) throw new Error(`fixture lacks ${kind}.${name}`);
    return found;
}
const qconnChange = (change: Partial<CargoDependency>): Mutate => (packages) => Object.assign(dependency(packages, "voboost-qconn", "normal"), change);
const ed25519Change = (change: Partial<CargoDependency>, kind: DependencyKind = "normal"): Mutate => (packages) => Object.assign(dependency(packages, "ed25519-dalek", kind), change);

/** Every mutation changes one declared quantity; each must be refused by its own condition. */
export const DECLARATION_MUTATIONS: Mutation[] = [
    ["foreign client dependency", "normal dependency inventory differs", (values) => values.find((p) => p.name === "voboost-daemon")!.dependencies.push({ name: "reqwest", source: REGISTRY, req: "^0.12", kind: null, rename: null, optional: false, uses_default_features: true, features: [], target: null })],
    ["missing qconn owner", "normal dependency inventory differs", (values) => { const p = values.find((p) => p.name === "voboost-daemon")!; p.dependencies = p.dependencies.filter((d) => d.name !== "voboost-qconn"); }],
    ["old package alias", "daemon package missing", (values) => { values.find((p) => p.name === "voboost-daemon")!.name = "voboost-inject"; }],
    ["daemon outside the workspace", "daemon must be the workspace package", (values) => { values.find((p) => p.name === "voboost-daemon")!.manifest_path = "/elsewhere/daemon/Cargo.toml"; }],
    ["qconn foreign path", "normal.voboost-qconn must resolve", qconnChange({ path: "/elsewhere/common/qconn" })],
    ["qconn registry replacement", "normal.voboost-qconn must resolve", qconnChange({ source: REGISTRY })],
    ["qconn dependency alias", "normal.voboost-qconn uses unsupported", qconnChange({ rename: "foreign_transport" })],
    ["qconn optional dependency", "normal.voboost-qconn uses unsupported", qconnChange({ optional: true })],
    ["qconn changed defaults", "normal.voboost-qconn default features", qconnChange({ uses_default_features: false })],
    ["qconn extra features", "normal.voboost-qconn features differ", qconnChange({ features: ["net"] })],
    ["qconn version drift", "normal.voboost-qconn requirement", qconnChange({ req: "^1.0.0" })],
    ["ed25519 version drift", "normal.ed25519-dalek requirement", ed25519Change({ req: "^3.0.0" })],
    ["old ed25519 pin", "normal.ed25519-dalek requirement", ed25519Change({ req: "=2.2.0" })],
    ["old ed25519 features", "normal.ed25519-dalek features differ", ed25519Change({ features: ["std", "zeroize"] })],
    ["sha2 version drift", "normal.sha2 requirement", (values) => { dependency(values, "sha2", "normal").req = "^0.11"; }],
    ["sha2 default features enabled", "normal.sha2 default features", (values) => { dependency(values, "sha2", "normal").uses_default_features = true; }],
    ["nix network feature", "normal.nix features differ", (values) => { dependency(values, "nix", "normal").features.push("net"); }],
    ["nix socket feature", "normal.nix features differ", (values) => { dependency(values, "nix", "normal").features.push("socket"); }],
    ["ed25519 default features enabled", "normal.ed25519-dalek default features", ed25519Change({ uses_default_features: true })],
    ["ed25519 foreign feature", "normal.ed25519-dalek features differ", ed25519Change({ features: ["alloc", "zeroize", "rand"] })],
    ["ed25519 dependency alias", "normal.ed25519-dalek uses unsupported", ed25519Change({ rename: "signing" })],
    ["ed25519 optional dependency", "normal.ed25519-dalek uses unsupported", ed25519Change({ optional: true })],
    ["ed25519 dev feature in production", "normal.ed25519-dalek features differ", ed25519Change({ features: ["alloc", "zeroize", "pem"] })],
    ["target-specific normal dependency", "normal.libc is target-specific", (values) => { dependency(values, "libc", "normal").target = 'cfg(target_os = "android")'; }],
    ["duplicate normal dependency", "duplicate normal dependency libc", (values) => { const p = values.find((p) => p.name === "voboost-daemon")!; p.dependencies.push({ ...dependency(values, "libc", "normal") }); }],
    ["dev ed25519 default features enabled", "dev.ed25519-dalek default features", ed25519Change({ uses_default_features: true }, "dev")],
    ["dev ed25519 without pem", "dev.ed25519-dalek features differ", ed25519Change({ features: ["alloc", "zeroize", "pkcs8"] }, "dev")],
    ["dev ed25519 without pkcs8", "dev.ed25519-dalek features differ", ed25519Change({ features: ["alloc", "zeroize", "pem"] }, "dev")],
    ["dev ed25519 version drift", "dev.ed25519-dalek requirement", ed25519Change({ req: "^3.0.0" }, "dev")],
    ["dev ed25519 dependency alias", "dev.ed25519-dalek uses unsupported", ed25519Change({ rename: "fixture_signing" }, "dev")],
    ["dev tempfile feature", "dev.tempfile features differ", (values) => { dependency(values, "tempfile", "dev").features.push("nightly"); }],
    ["dev target-specific dependency", "dev.tempfile is target-specific", (values) => { dependency(values, "tempfile", "dev").target = "cfg(unix)"; }],
    ["build dependency moved into production", "duplicate normal dependency anyhow", (values) => { dependency(values, "anyhow", "build").kind = null; }],
];

/** The reference passes; each mutation of the live declarations must be refused. */
export function auditDeclarationRegressions(packages: CargoPackage[], workspaceRoot: string): void {
    auditDeclarations(structuredClone(packages), workspaceRoot);
    for (const [name, refusal, mutate] of DECLARATION_MUTATIONS) {
        const changed = structuredClone(packages);
        mutate(changed);
        try {
            auditDeclarations(changed, workspaceRoot);
        } catch (error) {
            if (error instanceof Error && error.message.startsWith(refusal)) continue;
            throw error;
        }
        throw new Error(`dependency bypass accepted: ${name}`);
    }
}

function requireNode(metadata: CargoMetadata, id: string): CargoResolveNode {
    const node = metadata.resolve.nodes.find((item) => item.id === id);
    if (!node) throw new Error(`resolve lacks node ${id}`);
    return node;
}
function packageById(metadata: CargoMetadata, id: string): CargoPackage {
    const item = metadata.packages.find((candidate) => candidate.id === id);
    if (!item) throw new Error(`metadata lacks package ${id}`);
    return item;
}

// Even without dev edges, workspace feature unification can activate optional
// packages absent from both selected trees. This is not a list of build units.
export function productionClosure(metadata: CargoMetadata): Set<string> {
    return resolvedClosure(metadata, false);
}

function resolvedClosure(metadata: CargoMetadata, includeDev: boolean): Set<string> {
    const daemon = metadata.packages.find((item) => item.name === "voboost-daemon");
    if (!daemon) throw new Error("daemon package missing from Cargo metadata");
    if (metadata.resolve.root != null && metadata.resolve.root !== daemon.id) throw new Error("resolve root is not voboost-daemon");
    if (new Set(metadata.resolve.nodes.map((node) => node.id)).size !== metadata.resolve.nodes.length ||
        new Set(metadata.packages.map((item) => item.id)).size !== metadata.packages.length)
        throw new Error("duplicated Cargo package identity");
    const reached = new Set<string>([daemon.id]);
    const queue = [daemon.id];
    while (queue.length > 0) {
        const current = queue.shift()!;
        for (const edge of requireNode(metadata, current).deps) {
            if (!edge.dep_kinds?.length) throw new Error(`dependency ${edge.name} of ${current} lacks resolved kinds`);
            if (edge.dep_kinds.some(({ kind }) => kind !== null && kind !== "build" && kind !== "dev" && kind !== "normal"))
                throw new Error(`unknown dependency kind for ${edge.name}`);
            if (!includeDev && edge.dep_kinds.every(({ kind }) => kind === "dev")) continue;
            if (!reached.has(edge.pkg)) {
                reached.add(edge.pkg);
                queue.push(edge.pkg);
            }
        }
    }
    return reached;
}

// Cargo IDs for local packages contain absolute paths. Normalize only after
// binding local packages to their workspace directories and registry to lock.
function identity(item: CargoPackage): [string, string, string | null] {
    return [item.name, item.version, item.source];
}

export function auditResolveGraph(metadata: CargoMetadata, lock: LockPackage[]): Set<string> {
    const closure = productionClosure(metadata);
    const ownedPackages = new Map<string, CargoPackage>();
    const identities = new Set<string>();
    for (const id of resolvedClosure(metadata, true)) {
        const item = packageById(metadata, id);
        const key = JSON.stringify(identity(item));
        if (identities.has(key) || ownedPackages.has(item.name)) throw new Error(`second package id for ${item.name}`);
        identities.add(key);
        if (item.name.startsWith("voboost-")) {
            ownedPackages.set(item.name, item);
            const owned = FIRST_PARTY[item.name];
            if (item.name !== "voboost-daemon" && (owned === undefined || item.source !== null || resolve(dirname(item.manifest_path)) !== resolve(metadata.workspace_root, owned)))
                throw new Error(`first-party ${item.name} resolves outside the workspace`);
        } else if (item.source !== REGISTRY) {
            throw new Error(`${item.name} resolves to ${item.source ?? "a path"} instead of ${REGISTRY}`);
        }
        const locked = lock.filter((entry) => entry.name === item.name && entry.version === item.version && entry.source === item.source);
        if (locked.length !== 1) throw new Error(`${item.name} ${item.version} (${item.source ?? "path"}) is outside Cargo.lock`);
        if (CLIENTS.includes(item.name)) throw new Error(`network client ${item.name} is reachable from voboost-daemon`);
    }
    for (const [declared, expected] of Object.entries(FIRST_PARTY_EDGES)) {
        const decl = ownedPackages.get(declared);
        if (!decl || !closure.has(decl.id)) throw new Error(`${declared} is not reachable from voboost-daemon`);
        const edges = requireNode(metadata, decl.id).deps
            .filter((edge) => edge.dep_kinds?.some((item) => item.kind === null) && packageById(metadata, edge.pkg).name.startsWith("voboost-"))
            .map((edge) => packageById(metadata, edge.pkg).name);
        if (JSON.stringify(edges.sort()) !== JSON.stringify([...expected].sort()))
            throw new Error(`${declared} first-party edges differ: ${edges.join(", ")}`);
    }
    const daemon = ownedPackages.get("voboost-daemon")!;
    const devOnly = requireNode(metadata, daemon.id).deps
        .filter((edge, _, edges) => edge.dep_kinds?.some((kind) => kind.kind === "dev") &&
            !edges.some((other) => other.pkg === edge.pkg && other.dep_kinds?.some((kind) => kind.kind !== "dev")))
        .map((edge) => packageById(metadata, edge.pkg));
    for (const item of devOnly)
        if (closure.has(item.id)) throw new Error(`dev dependency ${item.name} reached the production closure`);
    return closure;
}

/** Properties that must hold on every platform regardless of the reviewed snapshot. */
export function auditFeatureProperties(features: Record<string, string[]>): void {
    const ed25519 = features["ed25519-dalek"];
    if (!ed25519) throw new Error("ed25519-dalek is absent from the production tree");
    for (const feature of ["alloc", "zeroize"])
        if (!ed25519.includes(feature)) throw new Error(`ed25519-dalek production features lack ${feature}`);
    for (const feature of ["pem", "pkcs8", "default"])
        if (ed25519.includes(feature)) throw new Error(`ed25519-dalek dev feature ${feature} reached production`);
    const nix = features["nix"];
    if (!nix) throw new Error("nix is absent from the production tree");
    for (const feature of ["socket", "net"])
        if (nix.includes(feature)) throw new Error(`nix feature ${feature} reached production`);
    if ("tempfile" in features) throw new Error("dev dependency tempfile reached production");
    for (const client of CLIENTS) if (client in features) throw new Error(`network client ${client} reached production`);
}

/** `cargo tree --prefix depth --format '{p}|{f}'`: every line must parse completely. */
export function parseTree(text: string): TreeEntry[] {
    const entries: TreeEntry[] = [];
    for (const line of text.split("\n")) {
        if (!line.trim()) continue;
        const match = /^(\d+)\s*(.+)$/.exec(line);
        if (!match) throw new Error(`cargo tree line is not depth-prefixed: ${line.trim()}`);
        const bar = match[2].indexOf("|");
        if (bar < 0) throw new Error(`cargo tree line lacks the {p}|{f} separator: ${line.trim()}`);
        const packageText = match[2].slice(0, bar);
        const featureText = match[2].slice(bar + 1);
        const space = packageText.indexOf(" ");
        const decorated = space < 0 ? null : /^v(\S+)(?: \((.+)\))?$/.exec(packageText.slice(space + 1));
        if (space < 0 || !decorated) throw new Error(`cargo tree package is not rendered as name vVERSION: ${line.trim()}`);
        const features = featureText === "" ? [] : featureText.split(",");
        if (features.some((feature) => !/^[\w+.-]+$/.test(feature)))
            throw new Error(`cargo tree features did not parse completely: ${line.trim()}`);
        entries.push({ depth: Number(match[1]), name: packageText.slice(0, space), version: decorated[1], decoration: decorated[2] ?? null, features });
    }
    if (entries.length === 0) throw new Blocked("cargo tree printed nothing");
    if (entries[0].depth !== 0 || entries.some((item) => item === entries[0] ? false : item.depth < 1))
        throw new Error("cargo tree does not start at the depth-0 root");
    return entries;
}

// Metadata includes workspace-unified optional dependencies. Pin its edges,
// but use the separate resolver-2 trees (not node.features) for actual units.
function graph(metadata: CargoMetadata): string[] {
    const result: string[] = [];
    for (const id of resolvedClosure(metadata, true)) {
        const parent = identity(packageById(metadata, id));
        for (const edge of requireNode(metadata, id).deps) {
            const child = identity(packageById(metadata, edge.pkg));
            for (const kind of edge.dep_kinds!) {
                result.push(JSON.stringify([parent, edge.name, child, kind.kind, kind.target]));
            }
        }
    }
    return result.sort();
}

export function treeProfile(entries: TreeEntry[], metadata: CargoMetadata, includeDev = false, triple = TARGET): TreeProfile {
    const packages = new Map<string, ProfilePackage>();
    const features: Record<string, string[]> = {};
    const stack: { id: string; name: string; host: boolean; edges: Map<string, number> }[] = [];
    const units: string[] = [];
    let pending = 0;
    for (const entry of entries) {
        const matches = metadata.packages.filter((item) => item.name === entry.name && item.version === entry.version);
        if (matches.length !== 1) throw new Error(`cargo tree package ${entry.name} v${entry.version} is not one metadata package`);
        const item = matches[0];
        if (entry.depth > stack.length) throw new Error("cargo tree skipped a depth");
        stack.length = entry.depth;
        const parent = stack.at(-1);
        const kinds = parent ? requireNode(metadata, parent.id).deps.filter((edge) => edge.pkg === item.id)
            .flatMap((edge) => edge.dep_kinds ?? []).filter(({ kind }) => includeDev || kind !== "dev")
            .map(({ kind }) => kind ?? "normal").sort() : [];
        if (parent && !kinds.length) throw new Error(`unresolved tree edge ${parent.name} -> ${entry.name}`);
        // Cargo 1.98 --no-dedupe emits normal, build, then dev siblings.
        // Resolve occurrences per parent instance, not by package id globally.
        const order = ["normal", "build", "dev"].filter(kind => kinds.includes(kind));
        if (parent && order.length > 1) {
            const occurrence = parent.edges.get(item.id) ?? 0;
            if (!order[occurrence]) throw new Error("duplicate Cargo tree edge");
            kinds.splice(0, kinds.length, order[occurrence]);
            parent.edges.set(item.id, occurrence + 1);
            if (!occurrence) pending += order.length;
            pending--;
        }
        const host = Boolean(parent?.host || entry.decoration === "proc-macro" || kinds.includes("build"));
        // x86_64 enables curve25519-dalek-derive. Its syn is not the
        // serde_derive unit; keep both identities in every descendant path.
        const linuxSyn = triple === "x86_64-unknown-linux-gnu" && item.name === "syn" && host &&
            ((parent?.name === "curve25519-dalek-derive" && item.version === "2.0.119") ||
             (parent?.name === "serde_derive" && item.version === "3.0.3"));
        if (triple === "x86_64-unknown-linux-gnu" && item.name === "syn" && !linuxSyn) throw new Error("unexpected Linux syn unit");
        const key = linuxSyn ? item.name + "@" + item.version : item.name;
        stack.push({ id: item.id, name: key, host, edges: new Map() });
        units.push(JSON.stringify([stack.map((node) => node.name), kinds, host ? "host" : "target", sorted(entry.features)]));
        if (packages.has(key) && packages.get(key)!.version !== item.version) throw new Error(`second id for ${item.name}`);
        packages.set(key, { name: item.name, version: item.version, source: item.source });
        features[key] = sorted([...(features[key] ?? []), ...entry.features]);
    }
    if (pending) throw new Error("incomplete Cargo tree edge kinds");
    return { packages: [...packages.values()].sort((a, b) => a.name === b.name ? a.version.localeCompare(b.version) : a.name < b.name ? -1 : 1), features, units: units.sort() };
}

function platform(metadata: CargoMetadata, production: TreeEntry[], dev: TreeEntry[], triple = TARGET) {
    for (const tree of [production, dev]) {
        if (tree[0]?.name !== "voboost-daemon") throw new Error("missing daemon tree root");
    }
    const release = treeProfile(production, metadata, false, triple);
    auditFeatureProperties(release.features);
    const tests = treeProfile(dev, metadata, true, triple);
    for (const feature of ["pem", "pkcs8", "alloc", "zeroize"]) {
        if (!tests.features["ed25519-dalek"]?.includes(feature)) throw new Error(`dev edge lacks ${feature}`);
    }
    if (!tests.features.tempfile) throw new Error("missing dev tempfile");
    for (const name of Object.keys(FIRST_PARTY_EDGES)) {
        if (!release.features[name]) throw new Error(`missing production package ${name}`);
    }
    return { production: release, dev: tests, graph: graph(metadata) };
}

export function buildProfile(metadata: CargoMetadata, android: TreeEntry[], androidDev: TreeEntry[],
    host: string, hostMetadata: CargoMetadata, native: TreeEntry[], nativeDev: TreeEntry[]): CargoProfile {
    const target = platform(metadata, android, androidDev);
    return {
        schemaVersion: 1, reviewed: false, target: TARGET, toolchain: TOOLCHAIN, reviewedFrom: null,
        android: target.production, androidDev: target.dev, graph: target.graph,
        hosts: { [host]: platform(hostMetadata, native, nativeDev, host) },
    };
}

export function auditProfile(observed: CargoProfile, reviewed: CargoProfile | null): void {
    if (!reviewed?.reviewed || !reviewed.reviewedFrom || reviewed.reviewed !== true) throw new Blocked(`reviewed ${PROFILE} required`);
    if (reviewed.schemaVersion !== 1 || reviewed.target !== TARGET || reviewed.toolchain !== TOOLCHAIN) throw new Error("profile identity differs");
    const host = Object.keys(observed.hosts)[0];
    if (!reviewed.hosts?.[host]) throw new Blocked(`unreviewed host ${host}`);
    for (const [label, actual, expected] of [
        ["Android graph", observed.graph, reviewed.graph], ["Android production", observed.android, reviewed.android],
        ["Android dev", observed.androidDev, reviewed.androidDev], [host, observed.hosts[host], reviewed.hosts[host]],
    ] as const) {
        if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(`${label} differs from reviewed profile`);
    }
}

// Each --bin invocation must account for its whole Android production tree.
// Host build scripts and proc macros cannot satisfy a target unit.
export function auditArtifacts(logs: Record<Role, string>, metadata: CargoMetadata, profile: TreeProfile, target = targetDirectory()): void {
    const expected = new Map<string, string>();
    const scripts = new Set<string>();
    for (const unit of profile.units) {
        const [path, , side, features] = JSON.parse(unit);
        const name = path.at(-1);
        const selected = profile.packages.filter(item => item.name === name);
        if (selected.length !== 1) throw new Error(`missing or ambiguous package ${name}`);
        const matches = metadata.packages.filter(item => item.name === name &&
            item.version === selected[0].version && item.source === selected[0].source);
        if (matches.length !== 1) throw new Error(`missing or ambiguous identity ${name}`);
        const pkg = matches[0], key = side + ":" + pkg.id;
        const encoded = JSON.stringify(features);
        if (expected.has(key) && expected.get(key) !== encoded) throw new Error(`ambiguous features ${key}`);
        expected.set(key, encoded);
        // Identical custom-build compilations are shared, but the program
        // executes separately for each destination (including both anyhows).
        if (pkg.targets.some(t => exactKind(t.kind, "custom-build"))) {
            expected.set("script:" + pkg.id + encoded, encoded);
            scripts.add(key);
        }
    }
    const directory = artifactDirectory(target), host = resolve(ROOT, target, "release");
    if (!metadata.target_directory || artifactDirectory(metadata.target_directory) !== directory)
        throw new Error("Cargo metadata names another target directory");
    for (const role of ROLES) {
        const seen = new Set<string>(), pending = new Set(scripts);
        let finished = false, binary = false;
        const sideOf = (file: string) => {
            if (resolve(file) === file) {
                if (file.startsWith(host + "/")) return "host";
                if (file.startsWith(directory + "/")) return "target";
            }
            throw new Error(`${role}: incomplete or mixed release paths`);
        };
        for (const line of logs[role].split("\n").filter(Boolean)) {
            const record = JSON.parse(line);
            if (finished) throw new Error(`${role}: trailing build records`);
            if (record.reason === "build-finished") {
                if (record.success !== true) throw new Error(`${role}: build failed`);
                finished = true;
                continue;
            }
            const id = record.package_id;
            if (record.reason === "build-script-executed") {
                if (!pending.delete(sideOf(record.out_dir) + ":" + id)) throw new Error("unexpected build script execution");
                continue;
            }
            if (record.reason === "compiler-message") continue;
            if (record.reason !== "compiler-artifact") throw new Error("unknown Cargo message");
            const files: string[] = record.filenames;
            if (!Array.isArray(files) || !files.length || record.profile.test !== false ||
                files.some(file => sideOf(file) !== sideOf(files[0]))) throw new Error(`${role}: incomplete or mixed release paths`);
            const side = sideOf(files[0]), kinds = record.target.kind;
            const script = exactKind(kinds, "custom-build");
            if (script && side !== "host") throw new Error("foreign library target");
            const features = JSON.stringify([...record.features].sort());
            const key = script ? "script:" + id + features : side + ":" + id;
            if (seen.has(key) || expected.get(key) !== features) throw new Error(`unexpected release unit ${key}`);
            const pkg = packageById(metadata, id);
            const matches = (kind: string) => exactKind(kinds, kind) && pkg.targets.some(t =>
                t.name === record.target.name && exactKind(t.kind, kind));
            if (!script && pkg.name === "voboost-daemon") {
                const file = resolve(directory, role);
                if (record.fresh !== false || record.target.name !== role || !matches("bin") || record.executable !== file ||
                    files.length !== 1 || files[0] !== file) throw new Error(`${role}: wrong executable`);
                binary = true;
            } else if (record.executable != null || ROLES.some(name => files.includes(resolve(directory, name))) ||
                !(script ? matches("custom-build") : matches("lib") || (side === "host" && matches("proc-macro")))) {
                throw new Error(`${role}: foreign library target ${record.target.name}`);
            }
            if (typeof record.fresh !== "boolean" || (role === ROLES[0] && record.fresh))
                throw new Error("cached or unknown unit in clean build: " + key);
            seen.add(key);
        }
        if (!finished || !binary || pending.size || seen.size !== expected.size)
            throw new Error(`${role}: incomplete compiler-artifact evidence`);
    }
}

/** The pinned toolchain, offline and locked; any failure is a missing input, never a pass. */
function cargo(arguments_: string[], target = targetDirectory()): string {
    const result = spawnSync("cargo", arguments_, { cwd: ROOT, encoding: "utf8", maxBuffer: 128 * 1024 * 1024,
        env: { ...process.env, CARGO_TARGET_DIR: target } });
    if (result.error) throw new Blocked(`cargo ${arguments_.join(" ")}: ${result.error.message}`);
    if (result.status !== 0)
        throw new Blocked(`cargo ${arguments_.join(" ")} failed (${result.status}); an offline 1.98.0 cache with the locked graph is required: ${result.stderr.trim().split("\n").at(-1)}`);
    return result.stdout;
}
const TREE = ["tree", "--offline", "--locked", "-p", "voboost-daemon", "--no-dedupe", "--prefix", "depth", "--format", "{p}|{f}"];

function gate(): void {
    const candidate = process.argv.includes("--candidate");
    const release = process.argv.includes("--release") ? beginAudit("hardened") : undefined;
    let observed: CargoProfile | undefined;
    let metadata: CargoMetadata | undefined;
    let native: CargoMetadata | undefined;
    const actualHost = release?.environment.host ?? cargoHost();
    const projectLinux = process.argv.includes("--project-linux");
    if (projectLinux && (!candidate || release)) throw new Error("Linux projection is candidate-only, not release evidence");
    const host = projectLinux ? HOSTS[0] : actualHost;
    const inspect = (target: string, directory = targetDirectory()) => {
        const data: CargoMetadata = JSON.parse(cargo(["metadata", "--offline", "--locked", "--format-version", "1", "--filter-platform", target], directory));
        auditDeclarationRegressions(data.packages, data.workspace_root);
        auditResolveGraph(data, parseLock(readFileSync(resolve(ROOT, "Cargo.lock"), "utf8")));
        return data;
    };
    const tree = (target: string, dev = false) => parseTree(cargo([...TREE, "--target", target, "-e", dev ? "normal,build,dev" : "normal,build"]));
    const releasing = release !== undefined;
    let reviewed = false;
    layers("Cargo", [
        { name: "locked declarations and reachable graphs", check() {
            metadata = inspect(TARGET, release ? resolve(release.generation, "second") : targetDirectory());
            native = inspect(host);
        } },
        { name: "reviewed production and dev units", check() {
            if (!metadata || !native) throw new Blocked("missing metadata");
            observed = buildProfile(metadata, tree(TARGET), tree(TARGET, true), host, native, tree(host), tree(host, true));
            if (candidate) {
                if (!releasing) console.log(JSON.stringify(projectLinux ? { reviewed: false, projectedFrom: actualHost, hosts: observed.hosts } : observed, null, 2));
                throw new Blocked("candidate only; independent review required");
            }
            const reference: CargoProfile = JSON.parse(readFileSync(resolve(ROOT, PROFILE), "utf8"));
            if (reference.reviewedFrom !== REVIEWED_FROM || Object.keys(reference.hosts).length !== HOSTS.length ||
                HOSTS.some(key => !reference.hosts[key]?.production.units.length || !reference.hosts[key].dev.units.length ||
                    !reference.hosts[key].graph.length)) throw new Blocked("missing reviewed Cargo host or source");
            auditProfile(observed, reference);
            reviewed = true;
        } },
        ...(releasing ? [{ name: "final Android compiler-artifact", check() {
            if (!metadata || !observed) throw new Blocked("missing production tree");
            const first = resolve(release.generation, "first");
            const firstMetadata = inspect(TARGET, first);
            if (JSON.stringify(graph(firstMetadata)) !== JSON.stringify(observed.graph)) throw new Error("Android graph changed between passes");
            auditArtifacts(release.firstLogs, firstMetadata, observed.android, first);
            auditArtifacts(release.logs, metadata, observed.android, resolve(release.generation, "second"));
            if (!candidate && !reviewed) throw new Blocked("Cargo review failed");
            release.complete("audited");
            const audited = openRelease("audited", release.token);
            if (audited.index !== release.index + 1) throw new Error("concurrent Cargo review");
            if (candidate) console.log(JSON.stringify(observed, null, 2));
            if (reviewed) audited.complete("reviewed");
        } }] : []),
    ]);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    try { gate(); } catch (error) {
        console.error(error);
        process.exitCode = error instanceof Blocked ? 2 : 1;
    }
}
